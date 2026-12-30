package edu.jefferson.spine.web;

import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.painmanagement.PainMedication;
import edu.jefferson.spine.painmanagement.PainMedicationService;
import edu.jefferson.spine.web.presenter.PainManagementPresenter;
import edu.jefferson.spine.web.presenter.PainMedicationsView;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Rails-style read-only collection controller for the patient's active spine pain medications
 * resource ({@code GET /patient/pain-management/medications}, {@code #index}).
 *
 * <p><strong>Data Provenance:</strong> Resolves patient identity and {@code FhirCallContext}
 * strictly from server-side session state via {@link PatientFhirCallContextResolver} (never from
 * client-supplied query or path parameters) and reads live Epic FHIR R4 (or the seeded loopback
 * HAPI FHIR R4 demo server when {@code spine.demo.enabled=true}) via {@link PainMedicationService}
 * ({@code GET /MedicationRequest?patient={id}&status=active&category=community,discharge}). Returns
 * the strictly read-only {@code #pain-medications} HTMX fragment for {@code HX-Request: true}, or
 * redirects direct browser visits to {@code /patient/pain-management}. Never auto-computes
 * anticoagulant or pre-operative medication holds.
 */
@Controller
@RequestMapping("/patient/pain-management/medications")
public class PatientPainMedicationsController {

    private final PainMedicationService painMedicationService;
    private final PainManagementPresenter painManagementPresenter;
    private final PatientFhirCallContextResolver contextResolver;

    public PatientPainMedicationsController(
            PainMedicationService painMedicationService,
            PainManagementPresenter painManagementPresenter,
            PatientFhirCallContextResolver contextResolver) {
        this.painMedicationService = painMedicationService;
        this.painManagementPresenter = painManagementPresenter;
        this.contextResolver = contextResolver;
    }

    /**
     * Renders the read-only {@code #pain-medications} HTMX fragment or redirects direct non-HTMX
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
     * @return {@code patient/painManagement/medications} for HTMX requests, or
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
            List<PainMedication> medications =
                    painMedicationService.loadMedications(resolved.fhirPatientId(), resolved.callContext());
            PainMedicationsView view = painManagementPresenter.presentMedications(medications);
            model.addAttribute("medications", view);
            model.addAttribute("loadError", false);
        } catch (FhirDataUnavailableException ex) {
            model.addAttribute("loadError", true);
        }
        return "patient/painManagement/medications";
    }
}
