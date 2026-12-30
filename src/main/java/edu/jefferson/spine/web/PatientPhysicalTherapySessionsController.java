package edu.jefferson.spine.web;

import edu.jefferson.spine.config.PhysicalTherapyProperties;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyAuditActor;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyCompletedPage;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyManualSessionEntity;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyManualSessionInput;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyModality;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyService;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySessionNotFoundException;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySessionValidationException;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySessions;
import edu.jefferson.spine.web.presenter.PhysicalTherapyCompletedPageView;
import edu.jefferson.spine.web.presenter.PhysicalTherapyPresenter;
import edu.jefferson.spine.web.presenter.PhysicalTherapySessionsView;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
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
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Rails-style collection controller for the patient's Physical Therapy sessions resource
 * ({@code /patient/physical-therapy/sessions}: {@code #index}, {@code #create}, {@code #edit},
 * {@code #update}, {@code #destroy}).
 *
 * <p><strong>Data Provenance:</strong> Resolves patient identity and {@code FhirCallContext}
 * strictly from server-side session state via {@link PatientFhirCallContextResolver} (never from
 * client-supplied query or path parameters). Merges read-only Epic FHIR R4 (or loopback demo HAPI
 * FHIR R4) visits with locally persisted manual sessions in PostgreSQL table
 * {@code physical_therapy_manual_sessions} via {@link PhysicalTherapyService}. Direct non-HTMX {@code GET}
 * requests execute zero outbound FHIR calls.
 */
@Controller
@RequestMapping("/patient/physical-therapy/sessions")
public class PatientPhysicalTherapySessionsController {

    private static final List<PhysicalTherapyModality> ALL_MODALITIES = List.of(PhysicalTherapyModality.values());

    private final PhysicalTherapyService physicalTherapyService;
    private final PhysicalTherapyPresenter physicalTherapyPresenter;
    private final PatientFhirCallContextResolver contextResolver;
    private final PhysicalTherapyProperties ptProperties;

    /**
     * Creates the PT sessions controller.
     *
     * @param physicalTherapyService Physical Therapy domain orchestration service
     * @param physicalTherapyPresenter presenter formatting PT domain models into JTE view models
     * @param contextResolver shared server-side patient FHIR context resolver
     * @param ptProperties PT configuration properties providing lookback window length
     */
    public PatientPhysicalTherapySessionsController(
            PhysicalTherapyService physicalTherapyService,
            PhysicalTherapyPresenter physicalTherapyPresenter,
            PatientFhirCallContextResolver contextResolver,
            PhysicalTherapyProperties ptProperties) {
        this.physicalTherapyService = physicalTherapyService;
        this.physicalTherapyPresenter = physicalTherapyPresenter;
        this.contextResolver = contextResolver;
        this.ptProperties = ptProperties;
    }

    /**
     * Serves the instant contextual mobile shell on direct browser navigation, the full merged PT
     * HTMX fragment on {@code HX-Request: true}, or the next stateless completed-session slice on
     * {@code HX-Request: true} with {@code completed=true&page={n}}.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal.
     * Non-positive {@code page} values normalize to {@code 1}.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param htmxRequest {@code true} when invoked via HTMX ({@code HX-Request: true})
     * @param completed {@code true} to return only a completed-sessions pagination slice
     * @param page 1-indexed completed-sessions page number (defaults to {@code 1})
     * @param request current HTTP request used to resolve the session-backed OAuth2 token
     * @param model view model
     * @return JTE template path for shell, pagination slice, or full PT fragment
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token or upstream FHIR
     *     returns HTTP {@code 401}
     */
    @GetMapping
    public String index(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @RequestHeader(value = "HX-Request", defaultValue = "false") boolean htmxRequest,
            @RequestParam(name = "completed", defaultValue = "false") boolean completed,
            @RequestParam(name = "page", defaultValue = "1") int page,
            HttpServletRequest request,
            Model model) {
        model.addAttribute("displayName", principal.displayName());
        if (!htmxRequest) {
            return "patient/physicalTherapy/shell";
        }

        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        if (completed) {
            int normalizedPage = Math.max(1, page);
            model.addAttribute("requestedPage", normalizedPage);
            try {
                PhysicalTherapyCompletedPage completedPage = physicalTherapyService.loadCompletedPage(
                        resolved.patientUuid(), resolved.fhirPatientId(), resolved.callContext(), normalizedPage);
                PhysicalTherapyCompletedPageView view = physicalTherapyPresenter.presentCompletedPage(completedPage);
                model.addAttribute("completedPage", view);
                model.addAttribute("loadError", false);
            } catch (FhirDataUnavailableException ex) {
                model.addAttribute("loadError", true);
            }
            return "patient/physicalTherapy/completedPage";
        }

        populateFragmentFromService(resolved, principal.displayName(), model);
        return "patient/physicalTherapy/fragment";
    }

    /**
     * Validates and creates a new manual PT session in PostgreSQL ({@code sessions#create}),
     * returning HTTP {@code 422} with {@code #new-pt-form} on validation error, HTTP {@code 200}
     * with the refreshed {@code #pt-sessions} fragment for HTMX requests, or HTTP {@code 303}
     * redirect to {@code /patient/physical-therapy/sessions} for non-HTMX requests.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal
     * and a valid CSRF token.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param htmxRequest {@code true} when invoked via HTMX ({@code HX-Request: true})
     * @param form submitted manual session form fields
     * @param bindingResult Spring MVC binding result receiving inline validation errors
     * @param request current HTTP request
     * @param response current HTTP response (used for {@code 422} retargeting or {@code 303})
     * @param model view model
     * @return JTE template path for {@code #pt-sessions} or {@code #new-pt-form}, or {@code null}
     *     when issuing a {@code 303 See Other} redirect
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token or upstream FHIR
     *     returns HTTP {@code 401}
     */
    @PostMapping
    public @org.jspecify.annotations.Nullable String create(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @RequestHeader(value = "HX-Request", defaultValue = "false") boolean htmxRequest,
            @ModelAttribute("form") PhysicalTherapyManualSessionForm form,
            BindingResult bindingResult,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model) {
        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        LocalDate minDate = physicalTherapyService.minVisitDate();
        LocalDate maxDate = physicalTherapyService.today();

        PhysicalTherapyManualSessionInput input =
                form.validateAndConvert(minDate, maxDate, ptProperties.lookbackDays(), bindingResult);
        if (input == null) {
            return renderLogFormValidationError(form, bindingResult, minDate, maxDate, response, model);
        }

        try {
            PhysicalTherapySessions sessions = physicalTherapyService.createManualSession(
                    resolved.patientUuid(),
                    resolved.fhirPatientId(),
                    resolved.callContext(),
                    input,
                    actorFrom(principal, request));
            if (!htmxRequest) {
                response.setStatus(HttpServletResponse.SC_SEE_OTHER);
                response.setHeader("Location", "/patient/physical-therapy/sessions");
                return null;
            }
            populateFragment(sessions, principal.displayName(), model);
            model.addAttribute("toastMessageKey", "patient.pt.toast.created");
            return "patient/physicalTherapy/fragment";
        } catch (PhysicalTherapySessionValidationException ex) {
            bindingResult.rejectValue(ex.field(), "invalid", ex.userMessage());
            return renderLogFormValidationError(form, bindingResult, minDate, maxDate, response, model);
        } catch (FhirDataUnavailableException ex) {
            if (!htmxRequest) {
                response.setStatus(HttpServletResponse.SC_SEE_OTHER);
                response.setHeader("Location", "/patient/physical-therapy/sessions");
                return null;
            }
            model.addAttribute("loadError", true);
            model.addAttribute("toastMessageKey", "patient.pt.toast.created");
            return "patient/physicalTherapy/fragment";
        }
    }

    /**
     * Renders the inline edit form partial for an owned manual PT session ({@code sessions#edit}).
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param sessionId UUID of the manual PT session to edit
     * @param request current HTTP request
     * @param model view model
     * @return {@code patient/physicalTherapy/editForm}
     * @throws PhysicalTherapySessionNotFoundException mapped to HTTP {@code 404} when absent or owned by another
     *     patient
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token
     */
    @GetMapping("/{sessionId}/edit")
    public String edit(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @PathVariable("sessionId") UUID sessionId,
            HttpServletRequest request,
            Model model) {
        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        PhysicalTherapyManualSessionEntity entity =
                physicalTherapyService.loadManualSessionForEdit(resolved.patientUuid(), sessionId);
        populateEditModel(
                sessionId,
                PhysicalTherapyManualSessionForm.fromEntity(entity),
                ValidationHelper.empty(),
                physicalTherapyService.minVisitDate(),
                physicalTherapyService.today(),
                model);
        return "patient/physicalTherapy/editForm";
    }

    /**
     * Updates an owned manual PT session ({@code sessions#update}), returning HTTP {@code 422} with
     * the inline edit form on validation error, HTTP {@code 404} on missing/unowned IDs, or HTTP
     * {@code 200} with the refreshed {@code #pt-sessions} fragment.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal
     * and a valid CSRF token. Ownership is verified before validating input so unowned IDs never
     * leak existence via HTTP {@code 422}.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param sessionId UUID of the manual PT session to update
     * @param form submitted replacement fields
     * @param bindingResult Spring MVC binding result receiving inline validation errors
     * @param request current HTTP request
     * @param response current HTTP response
     * @param model view model
     * @return {@code patient/physicalTherapy/fragment} on success, or
     *     {@code patient/physicalTherapy/editForm} on HTTP {@code 422}
     * @throws PhysicalTherapySessionNotFoundException mapped to HTTP {@code 404} when absent or owned by another
     *     patient
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token or upstream FHIR
     *     returns HTTP {@code 401}
     */
    @PatchMapping("/{sessionId}")
    public String update(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @PathVariable("sessionId") UUID sessionId,
            @ModelAttribute("form") PhysicalTherapyManualSessionForm form,
            BindingResult bindingResult,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model) {
        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        // Verify ownership first so unowned IDs return 404 instead of leaking validation details.
        physicalTherapyService.loadManualSessionForEdit(resolved.patientUuid(), sessionId);

        LocalDate minDate = physicalTherapyService.minVisitDate();
        LocalDate maxDate = physicalTherapyService.today();
        PhysicalTherapyManualSessionInput input =
                form.validateAndConvert(minDate, maxDate, ptProperties.lookbackDays(), bindingResult);
        if (input == null) {
            return renderEditFormValidationError(sessionId, form, bindingResult, minDate, maxDate, response, model);
        }

        try {
            PhysicalTherapySessions sessions = physicalTherapyService.updateManualSession(
                    resolved.patientUuid(),
                    resolved.fhirPatientId(),
                    resolved.callContext(),
                    sessionId,
                    input,
                    actorFrom(principal, request));
            populateFragment(sessions, principal.displayName(), model);
            model.addAttribute("toastMessageKey", "patient.pt.toast.updated");
            return "patient/physicalTherapy/fragment";
        } catch (PhysicalTherapySessionValidationException ex) {
            bindingResult.rejectValue(ex.field(), "invalid", ex.userMessage());
            return renderEditFormValidationError(sessionId, form, bindingResult, minDate, maxDate, response, model);
        } catch (FhirDataUnavailableException ex) {
            model.addAttribute("loadError", true);
            model.addAttribute("toastMessageKey", "patient.pt.toast.updated");
            return "patient/physicalTherapy/fragment";
        }
    }

    /**
     * Hard-deletes an owned manual PT session ({@code sessions#destroy}), commits
     * {@code PHYSICAL_THERAPY_SESSION_DELETED}, and returns the refreshed {@code #pt-sessions} fragment.
     *
     * <p><strong>Preconditions:</strong> Requires an authenticated {@code ROLE_PATIENT} principal
     * and a valid CSRF token.
     *
     * @param principal server-side authenticated patient principal
     * @param authentication current Spring Security authentication
     * @param sessionId UUID of the manual PT session to delete
     * @param request current HTTP request
     * @param model view model
     * @return {@code patient/physicalTherapy/fragment}
     * @throws PhysicalTherapySessionNotFoundException mapped to HTTP {@code 404} when absent or owned by another
     *     patient
     * @throws FhirUnauthorizedException when an Epic session lacks a valid token or upstream FHIR
     *     returns HTTP {@code 401}
     */
    @DeleteMapping("/{sessionId}")
    public String destroy(
            @AuthenticationPrincipal SpineUserPrincipal principal,
            Authentication authentication,
            @PathVariable("sessionId") UUID sessionId,
            HttpServletRequest request,
            Model model) {
        PatientFhirCallContextResolver.ResolvedPatientContext resolved =
                contextResolver.resolve(principal, authentication, request);
        try {
            PhysicalTherapySessions sessions = physicalTherapyService.deleteManualSession(
                    resolved.patientUuid(),
                    resolved.fhirPatientId(),
                    resolved.callContext(),
                    sessionId,
                    actorFrom(principal, request));
            populateFragment(sessions, principal.displayName(), model);
            model.addAttribute("toastMessageKey", "patient.pt.toast.deleted");
            return "patient/physicalTherapy/fragment";
        } catch (FhirDataUnavailableException ex) {
            model.addAttribute("loadError", true);
            model.addAttribute("toastMessageKey", "patient.pt.toast.deleted");
            return "patient/physicalTherapy/fragment";
        }
    }

    /**
     * Maps missing or unowned manual PT sessions cleanly to HTTP {@code 404} without exposing
     * cross-patient existence.
     *
     * @param ex not-found exception
     * @return empty HTTP {@code 404} response
     */
    @ExceptionHandler(PhysicalTherapySessionNotFoundException.class)
    public ResponseEntity<Void> handleNotFound(PhysicalTherapySessionNotFoundException ex) {
        return ResponseEntity.notFound().build();
    }

    private void populateFragmentFromService(
            PatientFhirCallContextResolver.ResolvedPatientContext resolved, String displayName, Model model) {
        try {
            PhysicalTherapySessions sessions = physicalTherapyService.loadSessions(
                    resolved.patientUuid(), resolved.fhirPatientId(), resolved.callContext());
            populateFragment(sessions, displayName, model);
        } catch (FhirDataUnavailableException ex) {
            model.addAttribute("loadError", true);
        }
    }

    private void populateFragment(PhysicalTherapySessions sessions, String displayName, Model model) {
        PhysicalTherapySessionsView view = physicalTherapyPresenter.presentSessions(sessions, displayName);
        model.addAttribute("sessions", view);
        model.addAttribute("loadError", false);
        model.addAttribute("logForm", PhysicalTherapyManualSessionForm.blankWithDate(sessions.maxVisitDate()));
        model.addAttribute("logValidation", ValidationHelper.empty());
        model.addAttribute("minVisitDateIso", sessions.minVisitDate().toString());
        model.addAttribute("maxVisitDateIso", sessions.maxVisitDate().toString());
        model.addAttribute("modalities", ALL_MODALITIES);
    }

    private String renderLogFormValidationError(
            PhysicalTherapyManualSessionForm form,
            BindingResult bindingResult,
            LocalDate minDate,
            LocalDate maxDate,
            HttpServletResponse response,
            Model model) {
        response.setStatus(HttpStatus.UNPROCESSABLE_CONTENT.value());
        response.setHeader("HX-Retarget", "#new-pt-form");
        response.setHeader("HX-Reswap", "outerHTML");
        model.addAttribute("form", form);
        model.addAttribute("validation", new ValidationHelper(bindingResult));
        model.addAttribute("minVisitDateIso", minDate.toString());
        model.addAttribute("maxVisitDateIso", maxDate.toString());
        model.addAttribute("modalities", ALL_MODALITIES);
        model.addAttribute("locationSuggestions", List.of());
        return "patient/physicalTherapy/logForm";
    }

    private String renderEditFormValidationError(
            UUID sessionId,
            PhysicalTherapyManualSessionForm form,
            BindingResult bindingResult,
            LocalDate minDate,
            LocalDate maxDate,
            HttpServletResponse response,
            Model model) {
        response.setStatus(HttpStatus.UNPROCESSABLE_CONTENT.value());
        response.setHeader("HX-Retarget", "#edit-pt-form-" + sessionId);
        response.setHeader("HX-Reswap", "outerHTML");
        populateEditModel(sessionId, form, new ValidationHelper(bindingResult), minDate, maxDate, model);
        return "patient/physicalTherapy/editForm";
    }

    private static void populateEditModel(
            UUID sessionId,
            PhysicalTherapyManualSessionForm form,
            ValidationHelper validation,
            LocalDate minDate,
            LocalDate maxDate,
            Model model) {
        model.addAttribute("sessionId", sessionId);
        model.addAttribute("form", form);
        model.addAttribute("validation", validation);
        model.addAttribute("minVisitDateIso", minDate.toString());
        model.addAttribute("maxVisitDateIso", maxDate.toString());
        model.addAttribute("modalities", ALL_MODALITIES);
    }

    private static PhysicalTherapyAuditActor actorFrom(SpineUserPrincipal principal, HttpServletRequest request) {
        return new PhysicalTherapyAuditActor(
                principal.actorIssuer(),
                principal.actorSubject(),
                principal.actorFhirUser(),
                principal.role(),
                request.getRemoteAddr());
    }
}
