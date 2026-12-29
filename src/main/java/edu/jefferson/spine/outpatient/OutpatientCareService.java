package edu.jefferson.spine.outpatient;

import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.fhir.FhirAppointmentLoader;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirAppointments;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirCallScope;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirResolvedActiveReferral;
import edu.jefferson.spine.fhir.FhirResolvedUpcomingVisit;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.fhir.FhirUpcomingVisitResolution;
import edu.jefferson.spine.fhir.PractitionerDirectory;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Orchestrates concurrent outpatient FHIR R4 appointment, practitioner, location, and referral reads
 * via {@link FhirAppointmentLoader} and {@link FhirCallScope}, applying spine classification and
 * telehealth detection to return pure domain records free of presentation formatting or UI copy.
 *
 * <p><strong>Data Provenance:</strong> Reads per session through {@link FhirAppointmentLoader}
 * routed by {@link FhirCallContext} (live Epic FHIR R4 for {@link FhirDataSource#EPIC}, or the
 * seeded loopback HAPI FHIR R4 demo server for {@link FhirDataSource#DEMO} when
 * {@code spine.demo.enabled=true}). Covers {@code Appointment} ({@code appointment} and
 * {@code surgery}), {@code Practitioner}, {@code PractitionerRole}, {@code Location}, and
 * {@code ServiceRequest}. Reads zero local clinical tables and performs no database writes.
 * Presentation formatting lives in {@code edu.jefferson.spine.web.presenter}.
 */
@Service
public class OutpatientCareService {

    private static final Logger log = LoggerFactory.getLogger(OutpatientCareService.class);
    private static final String DEFAULT_CLINICIAN_TEAM = "Jefferson Spine Care Team";

    private final FhirAppointmentLoader appointmentLoader;
    private final SpineVisitClassifier classifier;
    private final OutpatientProperties outpatientProperties;
    private final Clock clock;

    public OutpatientCareService(
            FhirAppointmentLoader appointmentLoader,
            SpineVisitClassifier classifier,
            OutpatientProperties outpatientProperties,
            Clock clock) {
        this.appointmentLoader = appointmentLoader;
        this.classifier = classifier;
        this.outpatientProperties = outpatientProperties;
        this.clock = clock;
    }

    /**
     * Loads and classifies the patient's upcoming outpatient spine schedule using concurrent FHIR
     * appointment, practitioner, location, and referral reads via the supplied
     * {@link FhirCallContext}.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code callContext} must come
     * from the server-side authenticated session principal and
     * {@code OAuth2AuthorizedClientRepository} (never from client request parameters).
     * {@code callContext} is passed explicitly into child virtual threads without relying on
     * thread-local {@code SecurityContextHolder}.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return pure domain {@link OutpatientSchedule}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirUnauthorizedException if any appointment, practitioner, location, or referral
     *     read returns HTTP {@code 401} (cancelling in-flight sibling subtasks immediately)
     * @throws FhirDataUnavailableException if any FHIR read fails with a non-{@code 401} error,
     *     times out, or is interrupted ({@code 404} on single-resource
     *     {@code Practitioner}/{@code Location} reads still maps to {@link Optional#empty()} in the
     *     gateway)
     */
    public OutpatientSchedule loadSchedule(String fhirPatientId, FhirCallContext callContext) {
        Instant now = clock.instant();
        ZoneId clinicZone = outpatientProperties.clinicTimezone();
        LocalDate clinicToday = LocalDate.ofInstant(now, clinicZone);

        long totalStart = System.nanoTime();

        long appointmentsStart = System.nanoTime();
        FhirAppointmentLoader.OutpatientAppointments fetchedAppointments =
                appointmentLoader.fetchClinicAndSurgeryAppointments(fhirPatientId, callContext, clinicToday);
        long appointmentsMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - appointmentsStart);

        List<FhirAppointmentSummary> candidateClinicVisits =
                FhirAppointments.filterAndSortUpcoming(fetchedAppointments.clinicAppointments(), now);
        List<FhirAppointmentSummary> candidateSurgeries =
                FhirAppointments.filterAndSortUpcoming(fetchedAppointments.surgeryAppointments(), now);

        long practitionersStart = System.nanoTime();
        List<FhirAppointmentSummary> upcomingCandidates =
                Stream.concat(candidateClinicVisits.stream(), candidateSurgeries.stream())
                        .toList();
        PractitionerDirectory practitioners = appointmentLoader.fetchPractitioners(upcomingCandidates, callContext);
        long practitionersMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - practitionersStart);

        List<FhirAppointmentSummary> preMatchedClinicVisits = candidateClinicVisits.stream()
                .filter(appt -> isSpineMatch(appt, practitioners))
                .toList();
        List<FhirAppointmentSummary> matchedSurgeries = candidateSurgeries.stream()
                .filter(appt -> isSpineMatch(appt, practitioners))
                .toList();

        long detailsStart = System.nanoTime();
        FhirUpcomingVisitResolution resolution = appointmentLoader.enrichUpcomingVisitsAndReferral(
                fhirPatientId,
                callContext,
                preMatchedClinicVisits,
                practitioners,
                classifier.delegate(),
                DEFAULT_CLINICIAN_TEAM);
        long detailsMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - detailsStart);

        List<SpineVisit> visits = resolution.upcomingVisits().stream()
                .map(OutpatientCareService::toSpineVisit)
                .toList();
        SpineReferral referral = resolution.activeReferral() != null && visits.isEmpty()
                ? toSpineReferral(resolution.activeReferral())
                : null;
        OutpatientStatus status = deriveStatus(matchedSurgeries, visits, referral);
        Instant nextSurgeryAt =
                matchedSurgeries.isEmpty() ? null : FhirAppointments.requireStart(matchedSurgeries.getFirst());

        long totalMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - totalStart);
        log.debug(
                "Outpatient FHIR pipeline completed: dataSource={}, appointmentsMs={}, practitionersMs={}, detailsMs={}, totalMs={}, visits={}, surgeries={}, referral={}",
                callContext.dataSource(),
                appointmentsMs,
                practitionersMs,
                detailsMs,
                totalMs,
                visits.size(),
                matchedSurgeries.size(),
                referral != null);

        return new OutpatientSchedule(status, nextSurgeryAt, visits, referral);
    }

    private boolean isSpineMatch(FhirAppointmentSummary appt, PractitionerDirectory practitioners) {
        return classifier.isSpineAppointment(
                appt, practitioners.practitionerFor(appt), practitioners.rolesFor(appt), null);
    }

    private static OutpatientStatus deriveStatus(
            List<FhirAppointmentSummary> matchedSurgeries,
            List<SpineVisit> visits,
            @Nullable SpineReferral activeReferral) {
        if (!matchedSurgeries.isEmpty()) {
            return OutpatientStatus.SURGERY_SCHEDULED;
        }
        if (!visits.isEmpty()) {
            return OutpatientStatus.VISIT_SCHEDULED;
        }
        if (activeReferral != null) {
            return OutpatientStatus.READY_TO_SCHEDULE;
        }
        return OutpatientStatus.OUTPATIENT_CARE;
    }

    private static SpineVisit toSpineVisit(FhirResolvedUpcomingVisit visit) {
        return new SpineVisit(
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

    private static SpineReferral toSpineReferral(FhirResolvedActiveReferral referral) {
        return new SpineReferral(
                referral.fhirReferralId(),
                referral.requesterDisplay(),
                referral.targetDisplay(),
                referral.description(),
                referral.authoredOn());
    }
}
