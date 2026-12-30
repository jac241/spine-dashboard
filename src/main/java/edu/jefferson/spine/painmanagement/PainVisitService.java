package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.fhir.FhirAppointmentLoader;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirResolvedActiveReferral;
import edu.jefferson.spine.fhir.FhirResolvedUpcomingVisit;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.fhir.FhirUpcomingVisitResolution;
import io.micrometer.observation.annotation.Observed;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Orchestrates read-only, upcoming-only Pain Management and PM&amp;R FHIR R4 visit and conditional
 * active-referral resolution via {@link FhirAppointmentLoader}.
 *
 * <p><strong>Data Provenance:</strong> Reads per session through {@link FhirAppointmentLoader}
 * reusing the existing 5-method {@code FhirOutpatientGateway} routed by {@link FhirCallContext}
 * (live Epic FHIR R4 for {@link FhirDataSource#EPIC}, or the seeded loopback HAPI FHIR R4 demo
 * server for {@link FhirDataSource#DEMO} when {@code spine.demo.enabled=true}). Queries
 * {@code Appointment} ({@code service-category=appointment}, {@code status=booked,arrived,checked-in},
 * {@code date=ge{today}}), deduplicated {@code Practitioner}, {@code PractitionerRole}, and
 * {@code Location}, plus conditional {@code ServiceRequest?patient={id}&status=active} only when
 * zero matched upcoming Pain Management visits remain. Performs zero {@code Procedure},
 * {@code MedicationRequest}, {@code Encounter}, or PostgreSQL reads or writes. Presentation
 * formatting lives in {@code edu.jefferson.spine.web.presenter}.
 */
@Service
public class PainVisitService {

    private static final Logger log = LoggerFactory.getLogger(PainVisitService.class);
    private static final String DEFAULT_CLINICIAN_TEAM = "Jefferson Pain Management Team";

    private final FhirAppointmentLoader appointmentLoader;
    private final PainManagementVisitClassifier classifier;
    private final OutpatientProperties outpatientProperties;
    private final Clock clock;

    public PainVisitService(
            FhirAppointmentLoader appointmentLoader,
            PainManagementVisitClassifier classifier,
            OutpatientProperties outpatientProperties,
            Clock clock) {
        this.appointmentLoader = appointmentLoader;
        this.classifier = classifier;
        this.outpatientProperties = outpatientProperties;
        this.clock = clock;
    }

    /**
     * Loads and classifies the patient's upcoming Pain Management visits and conditional active
     * referral.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code callContext} must come
     * from server-side authenticated session state (never from client-supplied request parameters).
     * {@code callContext} is propagated explicitly into virtual-thread subtasks without relying on
     * thread-local {@code SecurityContextHolder}.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return immutable {@link PainVisitsOverview} with upcoming visits ordered chronologically
     *     ascending
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any FHIR read returns HTTP {@code 401} (cancelling
     *     in-flight sibling subtasks immediately)
     * @throws FhirDataUnavailableException if any FHIR read fails with a non-{@code 401} error,
     *     times out, or is interrupted
     */
    @Observed(name = "spine.pain-management.load-visits")
    public PainVisitsOverview loadVisits(String fhirPatientId, FhirCallContext callContext) {
        Instant now = clock.instant();
        ZoneId clinicZone = outpatientProperties.clinicTimezone();
        LocalDate clinicToday = LocalDate.ofInstant(now, clinicZone);

        FhirUpcomingVisitResolution resolution = appointmentLoader.loadUpcomingVisitsAndReferral(
                fhirPatientId, callContext, clinicToday, now, classifier.delegate(), DEFAULT_CLINICIAN_TEAM);

        List<PainVisit> visits = resolution.upcomingVisits().stream()
                .map(PainVisitService::toPainVisit)
                .toList();
        PainReferral referral = resolution.activeReferral() != null && visits.isEmpty()
                ? toPainReferral(resolution.activeReferral())
                : null;
        PainVisitStatus status = deriveStatus(visits, referral);

        log.debug(
                "Pain Management visits pipeline completed: dataSource={}, visits={}, referral={}",
                callContext.dataSource(),
                visits.size(),
                referral != null);

        return new PainVisitsOverview(status, visits, referral);
    }

    /**
     * Loads the patient's compact Pain Management visit summary for the patient home card.
     *
     * <p>Invokes {@link #loadVisits(String, FhirCallContext)} directly on {@code this} (bypassing
     * the Spring AOP proxy), so calling {@code loadSummary} emits a single
     * {@code spine.pain-management.load-summary} observation rather than a duplicate nested
     * {@code spine.pain-management.load-visits} span.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code callContext} must come
     * from server-side authenticated session state (never from client-supplied request parameters).
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return immutable {@link PainVisitsSummary} containing zero placeholder procedure or
     *     medication counts
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any FHIR read returns HTTP {@code 401}
     * @throws FhirDataUnavailableException if any FHIR read fails with a non-{@code 401} error,
     *     times out, or is interrupted
     */
    @Observed(name = "spine.pain-management.load-summary")
    public PainVisitsSummary loadSummary(String fhirPatientId, FhirCallContext callContext) {
        PainVisitsOverview overview = loadVisits(fhirPatientId, callContext);
        PainVisit nextVisit = overview.upcomingVisits().isEmpty()
                ? null
                : overview.upcomingVisits().getFirst();
        return new PainVisitsSummary(
                overview.status(), overview.upcomingVisits().size(), nextVisit, overview.activeReferral());
    }

    private static PainVisitStatus deriveStatus(
            List<PainVisit> visits, @org.jspecify.annotations.Nullable PainReferral activeReferral) {
        if (!visits.isEmpty()) {
            return PainVisitStatus.VISIT_SCHEDULED;
        }
        if (activeReferral != null) {
            return PainVisitStatus.READY_TO_SCHEDULE;
        }
        return PainVisitStatus.NOT_SCHEDULED;
    }

    private static PainVisit toPainVisit(FhirResolvedUpcomingVisit visit) {
        return new PainVisit(
                visit.fhirAppointmentId(),
                visit.status(),
                visit.start(),
                visit.end(),
                visit.clinicianName(),
                visit.clinicianRoleOrSpecialty(),
                visit.clinicName(),
                visit.streetAddress(),
                visit.formattedAddress(),
                visit.clinicPhone(),
                visit.visitSummary(),
                visit.telehealth());
    }

    private static PainReferral toPainReferral(FhirResolvedActiveReferral referral) {
        return new PainReferral(
                referral.fhirReferralId(),
                referral.requesterDisplay(),
                referral.targetDisplay(),
                referral.description(),
                referral.authoredOn());
    }
}
