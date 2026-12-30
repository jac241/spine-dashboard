package edu.jefferson.spine.web;

import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.painmanagement.PainManagementAuditActor;
import edu.jefferson.spine.painmanagement.PainManagementManualVisitEntity;
import edu.jefferson.spine.painmanagement.PainManagementManualVisitInput;
import edu.jefferson.spine.painmanagement.PainManagementVisitNotFoundException;
import edu.jefferson.spine.painmanagement.PainManagementVisitValidationException;
import edu.jefferson.spine.painmanagement.PainVisitService;
import edu.jefferson.spine.painmanagement.PainVisitsOverview;
import edu.jefferson.spine.web.presenter.PainManagementPresenter;
import edu.jefferson.spine.web.presenter.PainVisitsView;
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
 * Rails-style collection controller for the patient's Pain Management visits resource
 * ({@code /patient/pain-management/visits}: {@code #index}, {@code #create}, {@code #edit},
 * {@code #update}, {@code #destroy}).
 *
 * <p><strong>Data Provenance:</strong> Resolves patient identity and {@code FhirCallContext}
 * strictly from server-side session state via {@link PatientFhirCallContextResolver} (never from
 * client-supplied query or path parameters). Merges read-only live Epic FHIR R4 (or the seeded
 * loopback HAPI FHIR R4 demo server when {@code spine.demo.enabled=true}) visits with locally
 * persisted manual outside visits in PostgreSQL table {@code pain_management_manual_visits} via
 * {@link PainVisitService}. Returns HTTP {@code 200} fragments for HTMX requests, redirects direct
 * non-HTMX {@code GET} visits and valid non-HTMX {@code POST} submissions ({@code 303 See Other})
 * to {@code /patient/pain-management}, returns HTTP {@code 422} inline forms on validation error,
 * and maps missing or cross-patient IDs to HTTP {@code 404}.
 */
@Controller
@RequestMapping("/patient/pain-management/visits")
public class PatientPainVisitsController {

    private final PainVisitService painVisitService;
    private final PainManagementPresenter painManagementPresenter;
    private final PatientFhirCallContextResolver contextResolver;

    public PatientPainVisitsController(
            PainVisitService painVisitService,
            PainManagementPresenter painManagementPresenter,
            PatientFhirCallContextResolver contextResolver) {
        this.painVisitService = painVisitService;
        this.painManagementPresenter = painManagementPresenter;
        this.contextResolver = contextResolver;
    }

    /**
     * Renders the merged {@code #pain-visits} HTMX fragment or redirects direct non-HTMX browser
     * requests to {@code /patient/pain-management}.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal.
     * Epic-authenticated sessions must hold a valid, unexpired server-side OAuth2 access token.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param htmxRequest {@code true} when invoked via HTMX ({@code HX-Request: true})
     * @param request current HTTP request used to resolve the session-backed OAuth2 token
     * @param model view model
     * @return {@code patient/painManagement/visits} for HTMX requests, or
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
            PainVisitsOverview overview = painVisitService.loadVisits(
                    resolved.patientUuid(), resolved.fhirPatientId(), resolved.callContext());
            populateVisitsFragment(overview, null, model);
        } catch (FhirDataUnavailableException ex) {
            model.addAttribute("loadError", true);
        }
        return "patient/painManagement/visits";
    }

    /**
     * Validates and creates a new manual outside Pain Management visit in PostgreSQL
     * ({@code visits#create}), returning HTTP {@code 422} with {@code #new-pain-visit-form} on
     * validation error, HTTP {@code 200} with refreshed {@code #pain-visits} and non-PHI toast for
     * HTMX requests, or HTTP {@code 303 See Other} to {@code /patient/pain-management} for non-HTMX
     * requests.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal
     * and a valid CSRF token.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param htmxRequest {@code true} when invoked via HTMX ({@code HX-Request: true})
     * @param form submitted manual outside visit form fields
     * @param bindingResult Spring MVC binding result receiving inline validation errors
     * @param request current HTTP request
     * @param response current HTTP response (used for {@code 422} retargeting or {@code 303})
     * @param model view model
     * @return template path for {@code #pain-visits} or {@code #new-pain-visit-form}, or
     *     {@code null} when issuing a {@code 303 See Other} redirect
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token or upstream FHIR
     *     returns HTTP {@code 401}
     */
    @PostMapping
    public @Nullable String create(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @RequestHeader(value = "HX-Request", defaultValue = "false") boolean htmxRequest,
            @ModelAttribute("form") PainManagementManualVisitForm form,
            BindingResult bindingResult,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model) {
        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        LocalDate minDate = painVisitService.minVisitDate();
        LocalDate maxDate = painVisitService.maxVisitDate();

        PainManagementManualVisitInput input = form.validateAndConvert(minDate, maxDate, bindingResult);
        if (input == null) {
            return renderCreateValidationError(form, bindingResult, minDate, maxDate, response, model);
        }

        try {
            PainVisitsOverview overview = painVisitService.createManualVisit(
                    resolved.patientUuid(),
                    resolved.fhirPatientId(),
                    resolved.callContext(),
                    input,
                    actorFrom(principal, request));
            if (!htmxRequest) {
                response.setStatus(HttpServletResponse.SC_SEE_OTHER);
                response.setHeader("Location", "/patient/pain-management");
                return null;
            }
            populateVisitsFragment(overview, "patient.pain.toast.created", model);
            return "patient/painManagement/visits";
        } catch (PainManagementVisitValidationException ex) {
            bindingResult.rejectValue(ex.field(), "invalid", ex.userMessage());
            return renderCreateValidationError(form, bindingResult, minDate, maxDate, response, model);
        } catch (FhirDataUnavailableException ex) {
            if (!htmxRequest) {
                response.setStatus(HttpServletResponse.SC_SEE_OTHER);
                response.setHeader("Location", "/patient/pain-management");
                return null;
            }
            model.addAttribute("loadError", true);
            model.addAttribute("toastMessageKey", "patient.pain.toast.created");
            return "patient/painManagement/visits";
        }
    }

    /**
     * Renders the inline edit form partial for an owned manual outside Pain Management visit
     * ({@code visits#edit}).
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param visitId UUID of the manual visit to edit
     * @param request current HTTP request
     * @param model view model
     * @return {@code patient/painManagement/visitForm}
     * @throws PainManagementVisitNotFoundException mapped to HTTP {@code 404} when absent or owned
     *     by another patient
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token
     */
    @GetMapping("/{visitId}/edit")
    public String edit(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @PathVariable("visitId") UUID visitId,
            HttpServletRequest request,
            Model model) {
        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        PainManagementManualVisitEntity entity =
                painVisitService.loadManualVisitForEdit(resolved.patientUuid(), visitId);
        populateFormModel(
                visitId,
                PainManagementManualVisitForm.fromEntity(entity),
                ValidationHelper.empty(),
                painVisitService.minVisitDate(),
                painVisitService.maxVisitDate(),
                model);
        return "patient/painManagement/visitForm";
    }

    /**
     * Updates an owned manual outside Pain Management visit ({@code visits#update}), returning HTTP
     * {@code 404} on missing/unowned IDs (checked before validation), HTTP {@code 422} with the
     * inline edit form on validation error, or HTTP {@code 200} with refreshed
     * {@code #pain-visits} and non-PHI toast.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal
     * and a valid CSRF token. Ownership is verified before input validation so cross-patient IDs
     * never leak existence via HTTP {@code 422}.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param visitId UUID of the manual visit to update
     * @param form submitted replacement fields
     * @param bindingResult Spring MVC binding result receiving inline validation errors
     * @param request current HTTP request
     * @param response current HTTP response
     * @param model view model
     * @return {@code patient/painManagement/visits} on success or FHIR outage, or
     *     {@code patient/painManagement/visitForm} on HTTP {@code 422}
     * @throws PainManagementVisitNotFoundException mapped to HTTP {@code 404} when absent or owned
     *     by another patient
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token or upstream FHIR
     *     returns HTTP {@code 401}
     */
    @PatchMapping("/{visitId}")
    public String update(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @PathVariable("visitId") UUID visitId,
            @ModelAttribute("form") PainManagementManualVisitForm form,
            BindingResult bindingResult,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model) {
        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        // Verify ownership before input validation so missing or cross-patient IDs return 404.
        painVisitService.loadManualVisitForEdit(resolved.patientUuid(), visitId);

        LocalDate minDate = painVisitService.minVisitDate();
        LocalDate maxDate = painVisitService.maxVisitDate();
        PainManagementManualVisitInput input = form.validateAndConvert(minDate, maxDate, bindingResult);
        if (input == null) {
            return renderEditValidationError(visitId, form, bindingResult, minDate, maxDate, response, model);
        }

        try {
            PainVisitsOverview overview = painVisitService.updateManualVisit(
                    resolved.patientUuid(),
                    resolved.fhirPatientId(),
                    resolved.callContext(),
                    visitId,
                    input,
                    actorFrom(principal, request));
            populateVisitsFragment(overview, "patient.pain.toast.updated", model);
            return "patient/painManagement/visits";
        } catch (PainManagementVisitValidationException ex) {
            bindingResult.rejectValue(ex.field(), "invalid", ex.userMessage());
            return renderEditValidationError(visitId, form, bindingResult, minDate, maxDate, response, model);
        } catch (FhirDataUnavailableException ex) {
            model.addAttribute("loadError", true);
            model.addAttribute("toastMessageKey", "patient.pain.toast.updated");
            return "patient/painManagement/visits";
        }
    }

    /**
     * Hard-deletes an owned manual outside Pain Management visit ({@code visits#destroy}), records
     * {@code PAIN_MANAGEMENT_VISIT_DELETED}, and returns the refreshed {@code #pain-visits}
     * fragment with a non-PHI toast.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal
     * and a valid CSRF token.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param visitId UUID of the manual visit to delete
     * @param request current HTTP request
     * @param model view model
     * @return {@code patient/painManagement/visits}
     * @throws PainManagementVisitNotFoundException mapped to HTTP {@code 404} when absent or owned
     *     by another patient
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token or upstream FHIR
     *     returns HTTP {@code 401}
     */
    @DeleteMapping("/{visitId}")
    public String destroy(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @PathVariable("visitId") UUID visitId,
            HttpServletRequest request,
            Model model) {
        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        try {
            PainVisitsOverview overview = painVisitService.deleteManualVisit(
                    resolved.patientUuid(),
                    resolved.fhirPatientId(),
                    resolved.callContext(),
                    visitId,
                    actorFrom(principal, request));
            populateVisitsFragment(overview, "patient.pain.toast.deleted", model);
        } catch (FhirDataUnavailableException ex) {
            model.addAttribute("loadError", true);
            model.addAttribute("toastMessageKey", "patient.pain.toast.deleted");
        }
        return "patient/painManagement/visits";
    }

    /**
     * Maps missing or unowned manual outside Pain Management visits cleanly to HTTP {@code 404}
     * without exposing cross-patient existence.
     *
     * @param ex not-found exception
     * @return empty HTTP {@code 404} response
     */
    @ExceptionHandler(PainManagementVisitNotFoundException.class)
    public ResponseEntity<Void> handleNotFound(PainManagementVisitNotFoundException ex) {
        return ResponseEntity.notFound().build();
    }

    private void populateVisitsFragment(PainVisitsOverview overview, @Nullable String toastMessageKey, Model model) {
        PainVisitsView view = painManagementPresenter.presentVisits(overview);
        model.addAttribute("visits", view);
        model.addAttribute("loadError", false);
        model.addAttribute("form", PainManagementManualVisitForm.blankWithDate(overview.defaultVisitDate()));
        model.addAttribute("validation", ValidationHelper.empty());
        model.addAttribute("minVisitDateIso", view.minVisitDateIso());
        model.addAttribute("maxVisitDateIso", view.maxVisitDateIso());
        model.addAttribute("formExpanded", false);
        model.addAttribute("toastMessageKey", toastMessageKey);
    }

    private static String renderCreateValidationError(
            PainManagementManualVisitForm form,
            BindingResult bindingResult,
            LocalDate minDate,
            LocalDate maxDate,
            HttpServletResponse response,
            Model model) {
        response.setStatus(HttpStatus.UNPROCESSABLE_CONTENT.value());
        response.setHeader("HX-Retarget", "#new-pain-visit-form");
        response.setHeader("HX-Reswap", "outerHTML");
        populateFormModel(null, form, new ValidationHelper(bindingResult), minDate, maxDate, model);
        return "patient/painManagement/visitForm";
    }

    private static String renderEditValidationError(
            UUID visitId,
            PainManagementManualVisitForm form,
            BindingResult bindingResult,
            LocalDate minDate,
            LocalDate maxDate,
            HttpServletResponse response,
            Model model) {
        response.setStatus(HttpStatus.UNPROCESSABLE_CONTENT.value());
        response.setHeader("HX-Retarget", "#edit-pain-visit-form-" + visitId);
        response.setHeader("HX-Reswap", "outerHTML");
        populateFormModel(visitId, form, new ValidationHelper(bindingResult), minDate, maxDate, model);
        return "patient/painManagement/visitForm";
    }

    private static void populateFormModel(
            @Nullable UUID visitId,
            PainManagementManualVisitForm form,
            ValidationHelper validation,
            LocalDate minDate,
            LocalDate maxDate,
            Model model) {
        model.addAttribute("visitId", visitId);
        model.addAttribute("form", form);
        model.addAttribute("validation", validation);
        model.addAttribute("minVisitDateIso", minDate.toString());
        model.addAttribute("maxVisitDateIso", maxDate.toString());
    }

    private static PainManagementAuditActor actorFrom(SpineUserPrincipal principal, HttpServletRequest request) {
        return new PainManagementAuditActor(
                principal.actorIssuer(),
                principal.actorSubject(),
                principal.actorFhirUser(),
                principal.role(),
                request.getRemoteAddr());
    }
}
