package edu.jefferson.spine.web;

import edu.jefferson.spine.audit.AuditActor;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.painmanagement.PainManagementManualProcedureEntity;
import edu.jefferson.spine.painmanagement.PainManagementManualProcedureInput;
import edu.jefferson.spine.painmanagement.PainManagementProcedureNotFoundException;
import edu.jefferson.spine.painmanagement.PainManagementProcedureValidationException;
import edu.jefferson.spine.painmanagement.PainProcedure;
import edu.jefferson.spine.painmanagement.PainProcedureService;
import edu.jefferson.spine.painmanagement.PainProceduresOverview;
import edu.jefferson.spine.web.presenter.PainManagementPresenter;
import edu.jefferson.spine.web.presenter.PainProceduresView;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Rails-style collection controller for the patient's Pain Management procedures resource
 * ({@code /patient/pain-management/procedures}: {@code #index}, {@code #create}, {@code #edit},
 * {@code #update}, {@code #destroy}).
 *
 * <p><strong>Data Provenance:</strong> Resolves patient identity and {@code FhirCallContext}
 * strictly from server-side session state via {@link PatientFhirCallContextResolver} (never from
 * client-supplied query or path parameters). Merges read-only live Epic FHIR R4 (or the seeded
 * loopback HAPI FHIR R4 demo server when {@code spine.demo.enabled=true}) {@code Procedure} reads
 * with locally persisted manual outside procedures in PostgreSQL table
 * {@code pain_management_manual_procedures} via {@link PainProcedureService}. Returns HTTP
 * {@code 200} fragments with non-PHI toasts for HTMX requests, redirects direct non-HTMX
 * {@code GET} requests and valid non-HTMX {@code POST} submissions ({@code 303 See Other}) to
 * {@code /patient/pain-management}, returns HTTP {@code 422} inline forms on validation error, and
 * maps missing or cross-patient IDs to HTTP {@code 404} (verified before input validation).
 */
@Controller
@RequestMapping("/patient/pain-management/procedures")
public class PatientPainProceduresController {

    private final PainProcedureService painProcedureService;
    private final PainManagementPresenter painManagementPresenter;
    private final PatientFhirCallContextResolver contextResolver;

    public PatientPainProceduresController(
            PainProcedureService painProcedureService,
            PainManagementPresenter painManagementPresenter,
            PatientFhirCallContextResolver contextResolver) {
        this.painProcedureService = painProcedureService;
        this.painManagementPresenter = painManagementPresenter;
        this.contextResolver = contextResolver;
    }

    /**
     * Renders the merged {@code #pain-procedures} HTMX fragment or redirects direct non-HTMX
     * browser requests to {@code /patient/pain-management}.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal.
     * Epic-authenticated sessions must hold a valid, unexpired server-side OAuth2 access token.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param htmxRequest {@code true} when invoked via HTMX ({@code HX-Request: true})
     * @param request current HTTP request used to resolve the session-backed OAuth2 token
     * @param model view model
     * @return {@code patient/painManagement/procedures} for HTMX requests, or
     *     {@code redirect:/patient/pain-management} for direct non-HTMX visits
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token or upstream FHIR
     *     returns HTTP {@code 401}
     */
    @GetMapping
    public String index(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @RequestHeader(value = "HX-Request", defaultValue = "false") boolean htmxRequest,
            HttpServletRequest request,
            Model model) {
        if (!htmxRequest) {
            return "redirect:/patient/pain-management";
        }

        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        try {
            PainProceduresOverview overview = painProcedureService.loadProcedures(
                    resolved.patientUuid(), resolved.fhirPatientId(), resolved.callContext());
            populateProceduresFragment(overview, null, model);
        } catch (FhirDataUnavailableException ex) {
            model.addAttribute("loadError", true);
        }
        return "patient/painManagement/procedures";
    }

    /**
     * Validates and creates a new manual outside spine pain procedure in PostgreSQL
     * ({@code procedures#create}), returning HTTP {@code 422} with {@code #new-pain-procedure-form}
     * on validation error, HTTP {@code 200} with refreshed {@code #pain-procedures} and non-PHI
     * toast for HTMX requests (including on post-commit FHIR outage), or HTTP {@code 303 See Other}
     * to {@code /patient/pain-management} for valid non-HTMX submissions.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal
     * and a valid CSRF token.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param htmxRequest {@code true} when invoked via HTMX ({@code HX-Request: true})
     * @param form submitted manual outside procedure form fields
     * @param bindingResult Spring MVC binding result receiving inline validation errors
     * @param request current HTTP request
     * @param response current HTTP response (used for {@code 422} retargeting or {@code 303})
     * @param model view model
     * @return template path for {@code #pain-procedures} or {@code #new-pain-procedure-form}, or
     *     {@code null} when issuing a {@code 303 See Other} redirect
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token or upstream FHIR
     *     returns HTTP {@code 401}
     */
    @PostMapping
    public @Nullable String create(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @RequestHeader(value = "HX-Request", defaultValue = "false") boolean htmxRequest,
            @ModelAttribute("form") PainManagementManualProcedureForm form,
            BindingResult bindingResult,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model) {
        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        LocalDate minDate = painProcedureService.minProcedureDate();
        LocalDate maxDate = painProcedureService.maxProcedureDate();

        PainManagementManualProcedureInput input = form.validateAndConvert(minDate, maxDate, bindingResult);
        if (input == null) {
            return renderCreateValidationError(form, bindingResult, minDate, maxDate, response, model);
        }

        try {
            PainProceduresOverview overview = painProcedureService.createManualProcedure(
                    resolved.patientUuid(),
                    resolved.fhirPatientId(),
                    resolved.callContext(),
                    input,
                    AuditActor.fromPrincipal(principal, request.getRemoteAddr()));
            if (!htmxRequest) {
                response.setStatus(HttpServletResponse.SC_SEE_OTHER);
                response.setHeader("Location", "/patient/pain-management");
                return null;
            }
            populateProceduresFragment(overview, "patient.pain.procedures.toast.created", model);
            return "patient/painManagement/procedures";
        } catch (PainManagementProcedureValidationException ex) {
            bindingResult.rejectValue(ex.field(), "invalid", ex.userMessage());
            return renderCreateValidationError(form, bindingResult, minDate, maxDate, response, model);
        } catch (FhirDataUnavailableException ex) {
            if (!htmxRequest) {
                response.setStatus(HttpServletResponse.SC_SEE_OTHER);
                response.setHeader("Location", "/patient/pain-management");
                return null;
            }
            model.addAttribute("loadError", true);
            model.addAttribute("toastMessageKey", "patient.pain.procedures.toast.created");
            return "patient/painManagement/procedures";
        }
    }

    /**
     * Renders a single owned manual outside spine pain procedure card ({@code procedures#show}) so
     * cancelling an inline edit restores only that card without discarding unrelated drafts or
     * re-querying Epic FHIR R4.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param htmxRequest {@code true} when invoked via HTMX ({@code HX-Request: true})
     * @param procedureId UUID of the manual procedure card to render
     * @param request current HTTP request
     * @param model view model
     * @return {@code patient/painManagement/procedureCard} for HTMX requests, or
     *     {@code redirect:/patient/pain-management} for direct non-HTMX visits
     * @throws PainManagementProcedureNotFoundException mapped to HTTP {@code 404} when absent or
     *     owned by another patient
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token
     */
    @GetMapping("/{procedureId}")
    public String show(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @RequestHeader(value = "HX-Request", defaultValue = "false") boolean htmxRequest,
            @PathVariable("procedureId") UUID procedureId,
            HttpServletRequest request,
            Model model) {
        if (!htmxRequest) {
            return "redirect:/patient/pain-management";
        }

        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        PainProcedure procedure = painProcedureService.loadManualProcedure(resolved.patientUuid(), procedureId);
        model.addAttribute("procedure", painManagementPresenter.presentProcedureCard(procedure));
        return "patient/painManagement/procedureCard";
    }

    /**
     * Renders the inline edit form partial for an owned manual outside spine pain procedure
     * ({@code procedures#edit}).
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param procedureId UUID of the manual procedure to edit
     * @param request current HTTP request
     * @param model view model
     * @return {@code patient/painManagement/procedureForm}
     * @throws PainManagementProcedureNotFoundException mapped to HTTP {@code 404} when absent or
     *     owned by another patient
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token
     */
    @GetMapping("/{procedureId}/edit")
    public String edit(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @PathVariable("procedureId") UUID procedureId,
            HttpServletRequest request,
            Model model) {
        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        PainManagementManualProcedureEntity entity =
                painProcedureService.loadManualProcedureForEdit(resolved.patientUuid(), procedureId);
        populateFormModel(
                procedureId,
                PainManagementManualProcedureForm.fromEntity(entity),
                ValidationHelper.empty(),
                painProcedureService.minProcedureDate(),
                painProcedureService.maxProcedureDate(),
                model);
        return "patient/painManagement/procedureForm";
    }

    /**
     * Updates an owned manual outside spine pain procedure ({@code procedures#update}), returning
     * HTTP {@code 404} on missing/unowned IDs (checked before validation), HTTP {@code 422} with
     * the inline edit form on validation error, or HTTP {@code 200} with refreshed
     * {@code #pain-procedures} and non-PHI toast (including on post-commit FHIR outage).
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal
     * and a valid CSRF token. Ownership is verified before input validation so cross-patient IDs
     * never leak existence via HTTP {@code 422}.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param procedureId UUID of the manual procedure to update
     * @param form submitted replacement fields
     * @param bindingResult Spring MVC binding result receiving inline validation errors
     * @param request current HTTP request
     * @param response current HTTP response
     * @param model view model
     * @return {@code patient/painManagement/procedures} on success or FHIR outage, or
     *     {@code patient/painManagement/procedureForm} on HTTP {@code 422}
     * @throws PainManagementProcedureNotFoundException mapped to HTTP {@code 404} when absent or
     *     owned by another patient
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token or upstream FHIR
     *     returns HTTP {@code 401}
     */
    @PatchMapping("/{procedureId}")
    public String update(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @PathVariable("procedureId") UUID procedureId,
            @ModelAttribute("form") PainManagementManualProcedureForm form,
            BindingResult bindingResult,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model) {
        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        // Verify ownership before input validation so missing or cross-patient IDs return 404.
        painProcedureService.loadManualProcedureForEdit(resolved.patientUuid(), procedureId);

        LocalDate minDate = painProcedureService.minProcedureDate();
        LocalDate maxDate = painProcedureService.maxProcedureDate();
        PainManagementManualProcedureInput input = form.validateAndConvert(minDate, maxDate, bindingResult);
        if (input == null) {
            return renderEditValidationError(procedureId, form, bindingResult, minDate, maxDate, response, model);
        }

        try {
            PainProceduresOverview overview = painProcedureService.updateManualProcedure(
                    resolved.patientUuid(),
                    resolved.fhirPatientId(),
                    resolved.callContext(),
                    procedureId,
                    input,
                    AuditActor.fromPrincipal(principal, request.getRemoteAddr()));
            populateProceduresFragment(overview, "patient.pain.procedures.toast.updated", model);
            return "patient/painManagement/procedures";
        } catch (PainManagementProcedureValidationException ex) {
            bindingResult.rejectValue(ex.field(), "invalid", ex.userMessage());
            return renderEditValidationError(procedureId, form, bindingResult, minDate, maxDate, response, model);
        } catch (FhirDataUnavailableException ex) {
            model.addAttribute("loadError", true);
            model.addAttribute("toastMessageKey", "patient.pain.procedures.toast.updated");
            return "patient/painManagement/procedures";
        }
    }

    /**
     * Hard-deletes an owned manual outside spine pain procedure ({@code procedures#destroy}),
     * records {@code PAIN_MANAGEMENT_PROCEDURE_DELETED}, and returns the refreshed
     * {@code #pain-procedures} fragment with a non-PHI toast (including on post-commit FHIR
     * outage).
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal
     * and a valid CSRF token.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param procedureId UUID of the manual procedure to delete
     * @param request current HTTP request
     * @param model view model
     * @return {@code patient/painManagement/procedures}
     * @throws PainManagementProcedureNotFoundException mapped to HTTP {@code 404} when absent or
     *     owned by another patient
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token or upstream FHIR
     *     returns HTTP {@code 401}
     */
    @DeleteMapping("/{procedureId}")
    public String destroy(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @PathVariable("procedureId") UUID procedureId,
            HttpServletRequest request,
            Model model) {
        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        try {
            PainProceduresOverview overview = painProcedureService.deleteManualProcedure(
                    resolved.patientUuid(),
                    resolved.fhirPatientId(),
                    resolved.callContext(),
                    procedureId,
                    AuditActor.fromPrincipal(principal, request.getRemoteAddr()));
            populateProceduresFragment(overview, "patient.pain.procedures.toast.deleted", model);
        } catch (FhirDataUnavailableException ex) {
            model.addAttribute("loadError", true);
            model.addAttribute("toastMessageKey", "patient.pain.procedures.toast.deleted");
        }
        return "patient/painManagement/procedures";
    }

    /**
     * Maps missing or unowned manual outside spine pain procedures cleanly to HTTP {@code 404}
     * without exposing cross-patient existence.
     *
     * @param ex not-found exception
     * @return empty HTTP {@code 404} response
     */
    @ExceptionHandler(PainManagementProcedureNotFoundException.class)
    public ResponseEntity<Void> handleNotFound(PainManagementProcedureNotFoundException ex) {
        return ResponseEntity.notFound().build();
    }

    private void populateProceduresFragment(
            PainProceduresOverview overview, @Nullable String toastMessageKey, Model model) {
        PainProceduresView view = painManagementPresenter.presentProcedures(overview);
        model.addAttribute("procedures", view);
        model.addAttribute("loadError", false);
        model.addAttribute("form", PainManagementManualProcedureForm.blankWithDate(overview.defaultProcedureDate()));
        model.addAttribute("validation", ValidationHelper.empty());
        model.addAttribute("minProcedureDateIso", view.minProcedureDateIso());
        model.addAttribute("maxProcedureDateIso", view.maxProcedureDateIso());
        model.addAttribute("formExpanded", false);
        model.addAttribute("toastMessageKey", toastMessageKey);
    }

    private static String renderCreateValidationError(
            PainManagementManualProcedureForm form,
            BindingResult bindingResult,
            LocalDate minDate,
            LocalDate maxDate,
            HttpServletResponse response,
            Model model) {
        response.setStatus(HttpStatus.UNPROCESSABLE_CONTENT.value());
        response.setHeader("HX-Retarget", "#new-pain-procedure-form");
        response.setHeader("HX-Reswap", "outerHTML");
        populateFormModel(null, form, new ValidationHelper(bindingResult), minDate, maxDate, model);
        return "patient/painManagement/procedureForm";
    }

    private static String renderEditValidationError(
            UUID procedureId,
            PainManagementManualProcedureForm form,
            BindingResult bindingResult,
            LocalDate minDate,
            LocalDate maxDate,
            HttpServletResponse response,
            Model model) {
        response.setStatus(HttpStatus.UNPROCESSABLE_CONTENT.value());
        response.setHeader("HX-Retarget", "#edit-pain-procedure-form-" + procedureId);
        response.setHeader("HX-Reswap", "outerHTML");
        populateFormModel(procedureId, form, new ValidationHelper(bindingResult), minDate, maxDate, model);
        return "patient/painManagement/procedureForm";
    }

    private static void populateFormModel(
            @Nullable UUID procedureId,
            PainManagementManualProcedureForm form,
            ValidationHelper validation,
            LocalDate minDate,
            LocalDate maxDate,
            Model model) {
        model.addAttribute("procedureId", procedureId);
        model.addAttribute("form", form);
        model.addAttribute("validation", validation);
        model.addAttribute("minProcedureDateIso", minDate.toString());
        model.addAttribute("maxProcedureDateIso", maxDate.toString());
    }
}
