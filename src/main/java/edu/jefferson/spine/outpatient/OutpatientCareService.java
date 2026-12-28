package edu.jefferson.spine.outpatient;

import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.fhir.FhirAppointmentLoader;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirAppointments;
import edu.jefferson.spine.fhir.FhirCallContext;
import edu.jefferson.spine.fhir.FhirCallScope;
import edu.jefferson.spine.fhir.FhirDataSource;
import edu.jefferson.spine.fhir.FhirDataUnavailableException;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirPractitionerRoleDetails;
import edu.jefferson.spine.fhir.FhirReferralSummary;
import edu.jefferson.spine.fhir.FhirUnauthorizedException;
import edu.jefferson.spine.fhir.PractitionerDirectory;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

    /**
     * Creates the outpatient care orchestration service.
     *
     * @param appointmentLoader shared concurrent FHIR R4 appointment batch loader
     * @param classifier configurable spine visit/surgery/referral classifier
     * @param outpatientProperties clinic timezone and classification configuration
     * @param clock injectable UTC clock for deterministic time-window cutoff evaluation
     */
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

        List<FhirAppointmentSummary> matchedClinicVisits = candidateClinicVisits.stream()
                .filter(appt -> isSpineMatch(appt, practitioners, null))
                .toList();
        List<FhirAppointmentSummary> matchedSurgeries = candidateSurgeries.stream()
                .filter(appt -> isSpineMatch(appt, practitioners, null))
                .toList();

        Map<String, FhirLocationDetails> locations = Map.of();
        FhirReferralSummary activeReferral = null;

        long detailsStart = System.nanoTime();
        if (!matchedClinicVisits.isEmpty()) {
            locations = appointmentLoader.fetchLocations(matchedClinicVisits, callContext);
            Map<String, FhirLocationDetails> resolvedLocations = locations;
            matchedClinicVisits = matchedClinicVisits.stream()
                    .filter(appt ->
                            isSpineMatch(appt, practitioners, FhirAppointments.locationFor(appt, resolvedLocations)))
                    .toList();
        }

        if (matchedClinicVisits.isEmpty()) {
            activeReferral = FhirAppointments.selectNewestActiveReferral(
                    appointmentLoader.fetchActiveReferrals(fhirPatientId, callContext), classifier::isSpineReferral);
        }
        long detailsMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - detailsStart);

        OutpatientStatus status = deriveStatus(matchedSurgeries, matchedClinicVisits, activeReferral);
        Instant nextSurgeryAt =
                matchedSurgeries.isEmpty() ? null : FhirAppointments.requireStart(matchedSurgeries.getFirst());
        List<SpineVisit> visits = buildVisits(matchedClinicVisits, practitioners, locations);
        SpineReferral referral = activeReferral != null && visits.isEmpty() ? buildReferral(activeReferral) : null;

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

    private boolean isSpineMatch(
            FhirAppointmentSummary appt, PractitionerDirectory practitioners, @Nullable FhirLocationDetails location) {
        return classifier.isSpineAppointment(
                appt, practitioners.practitionerFor(appt), practitioners.rolesFor(appt), location);
    }

    private static OutpatientStatus deriveStatus(
            List<FhirAppointmentSummary> matchedSurgeries,
            List<FhirAppointmentSummary> matchedClinicVisits,
            @Nullable FhirReferralSummary activeReferral) {
        if (!matchedSurgeries.isEmpty()) {
            return OutpatientStatus.SURGERY_SCHEDULED;
        }
        if (!matchedClinicVisits.isEmpty()) {
            return OutpatientStatus.VISIT_SCHEDULED;
        }
        if (activeReferral != null) {
            return OutpatientStatus.READY_TO_SCHEDULE;
        }
        return OutpatientStatus.OUTPATIENT_CARE;
    }

    private List<SpineVisit> buildVisits(
            List<FhirAppointmentSummary> matchedVisits,
            PractitionerDirectory practitioners,
            Map<String, FhirLocationDetails> locations) {
        List<SpineVisit> visits = new ArrayList<>(matchedVisits.size());
        for (FhirAppointmentSummary appt : matchedVisits) {
            FhirPractitionerDetails prac = practitioners.practitionerFor(appt);
            List<FhirPractitionerRoleDetails> roles = practitioners.rolesFor(appt);
            FhirLocationDetails location = FhirAppointments.locationFor(appt, locations);

            String clinicianName = FhirAppointments.resolveClinicianName(appt, prac, DEFAULT_CLINICIAN_TEAM);
            String roleOrSpecialty =
                    FhirAppointments.resolveRoleOrSpecialty(appt, roles, classifier::matchesSpineSpecialtyLabel);
            String clinicName = FhirAppointments.resolveClinicName(appt, location);
            boolean telehealth = classifier.isTelehealthVisit(appt, location);
            String streetAddress = location != null ? FhirAppointments.blankToNull(location.streetAddress()) : null;
            String formattedAddress =
                    location != null ? FhirAppointments.blankToNull(location.formattedAddress()) : null;
            String clinicPhone = location != null ? FhirAppointments.blankToNull(location.phone()) : null;
            String visitSummary = FhirAppointments.firstNonBlank(appt.appointmentType(), appt.description());

            visits.add(new SpineVisit(
                    appt.fhirId(),
                    appt.status(),
                    FhirAppointments.requireStart(appt),
                    appt.end(),
                    clinicianName,
                    roleOrSpecialty,
                    clinicName,
                    streetAddress,
                    formattedAddress,
                    clinicPhone,
                    visitSummary,
                    telehealth));
        }
        return List.copyOf(visits);
    }

    private static SpineReferral buildReferral(FhirReferralSummary referral) {
        String targetDisplay = referral.performerDisplays().isEmpty()
                ? null
                : referral.performerDisplays().getFirst();
        String codeText = referral.codes().isEmpty() ? null : referral.codes().getFirst();
        String description = FhirAppointments.firstNonBlank(codeText, referral.reasonText());
        return new SpineReferral(
                referral.fhirId(), referral.requesterDisplay(), targetDisplay, description, referral.authoredOn());
    }
}
