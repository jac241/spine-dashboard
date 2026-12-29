package edu.jefferson.spine.fhir;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.StructuredTaskScope;
import org.springframework.stereotype.Component;

/**
 * Coordinates concurrent, deduplicated outbound FHIR R4 batch reads for appointment-based domain
 * workflows on top of {@link FhirOutpatientGateway} and {@link FhirCallScope}.
 *
 * <p><strong>Data Provenance:</strong> Delegates every outbound request to
 * {@link FhirOutpatientGateway} using the caller's explicit {@link FhirCallContext} (live Epic FHIR
 * R4 for {@link FhirDataSource#EPIC}, or the seeded loopback HAPI FHIR R4 demo server for
 * {@link FhirDataSource#DEMO} when {@code spine.demo.enabled=true}). Covers {@code Appointment},
 * {@code Practitioner}, {@code PractitionerRole}, {@code Location}, and {@code ServiceRequest} with
 * zero local PostgreSQL reads or writes.
 */
@Component
public class FhirAppointmentLoader {

    private final FhirOutpatientGateway outpatientGateway;
    private final FhirCallScope callScope;

    public FhirAppointmentLoader(FhirOutpatientGateway outpatientGateway, FhirCallScope callScope) {
        this.outpatientGateway = outpatientGateway;
        this.callScope = callScope;
    }

    /**
     * Pair of concurrently fetched clinic ({@code appointment}) and surgical ({@code surgery})
     * appointment lists.
     *
     * <p><strong>Data Provenance:</strong> Fetched from FHIR R4 {@code GET /Appointment} via
     * {@link FhirOutpatientGateway}.
     *
     * @param clinicAppointments immutable list of {@code service-category=appointment} summaries
     * @param surgeryAppointments immutable list of {@code service-category=surgery} summaries
     */
    public record OutpatientAppointments(
            List<FhirAppointmentSummary> clinicAppointments, List<FhirAppointmentSummary> surgeryAppointments) {

        public OutpatientAppointments {
            clinicAppointments = List.copyOf(clinicAppointments);
            surgeryAppointments = List.copyOf(surgeryAppointments);
        }
    }

    /**
     * Concurrently fetches active clinic ({@code appointment}) and surgical ({@code surgery})
     * appointments starting on or after {@code clinicToday}.
     *
     * <p><strong>Data Provenance:</strong> Concurrent FHIR R4 {@code GET /Appointment} searches for
     * {@code service-category=appointment} and {@code service-category=surgery} with default active
     * statuses ({@code booked,arrived,checked-in}).
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code callContext} must come
     * from server-side authenticated session state (never client request parameters).
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param clinicToday inclusive start date filter in the clinic timezone
     * @return immutable pair of clinic and surgery appointment lists
     * @throws FhirUnauthorizedException if either subtask returns HTTP {@code 401}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirDataUnavailableException on non-{@code 401} FHIR failures, timeout, or
     *     interruption
     */
    public OutpatientAppointments fetchClinicAndSurgeryAppointments(
            String fhirPatientId, FhirCallContext callContext, LocalDate clinicToday) {
        return callScope.run("outpatient-appointments", scope -> {
            var clinicTask = scope.fork(
                    () -> outpatientGateway.fetchAppointments(fhirPatientId, callContext, "appointment", clinicToday));
            var surgeryTask = scope.fork(
                    () -> outpatientGateway.fetchAppointments(fhirPatientId, callContext, "surgery", clinicToday));
            scope.join();
            return new OutpatientAppointments(clinicTask.get(), surgeryTask.get());
        });
    }

    /**
     * Fetches patient appointments for a single {@code service-category}, status set, and inclusive
     * start date inside a timeout-bounded scope.
     *
     * <p><strong>Data Provenance:</strong> FHIR R4
     * {@code GET /Appointment?patient={id}&service-category={serviceCategory}&status={statuses}&date=ge{fromDate}}.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code callContext} must come
     * from server-side authenticated session state; {@code statuses} must contain at least one
     * non-blank status code.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param serviceCategory FHIR service-category code (for example, {@code appointment})
     * @param statuses non-empty collection of FHIR appointment status codes
     * @param fromDate inclusive start date filter in the clinic timezone
     * @return fetched appointment summaries
     * @throws IllegalArgumentException if {@code statuses} is empty or contains only blank values
     * @throws FhirUnauthorizedException if upstream FHIR returns HTTP {@code 401}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirDataUnavailableException on non-{@code 401} FHIR failures, timeout, or
     *     interruption
     */
    public List<FhirAppointmentSummary> fetchAppointments(
            String fhirPatientId,
            FhirCallContext callContext,
            String serviceCategory,
            Collection<String> statuses,
            LocalDate fromDate) {
        return callScope.runSingle(
                "appointments-" + serviceCategory,
                () -> outpatientGateway.fetchAppointments(
                        fhirPatientId, callContext, serviceCategory, statuses, fromDate));
    }

    /**
     * Deduplicates practitioner IDs across {@code appointments} and concurrently fetches each
     * {@code Practitioner} and {@code PractitionerRole} set.
     *
     * <p><strong>Data Provenance:</strong> Concurrent FHIR R4 {@code GET /Practitioner/{id}} and
     * {@code GET /PractitionerRole?practitioner={id}} calls via {@link FhirOutpatientGateway}.
     * HTTP {@code 404} on single-resource {@code Practitioner} reads maps to omission in the
     * returned directory.
     *
     * <p><strong>Preconditions:</strong> {@code callContext} must come from server-side
     * authenticated session state.
     *
     * @param appointments appointments whose referenced practitioners should be resolved
     * @param callContext immutable per-call routing and authorization context
     * @return immutable {@link PractitionerDirectory}, or {@link PractitionerDirectory#empty()} if
     *     no non-blank practitioner IDs are present
     * @throws FhirUnauthorizedException if any subtask returns HTTP {@code 401}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirDataUnavailableException on non-{@code 401} FHIR failures, timeout, or
     *     interruption
     */
    public PractitionerDirectory fetchPractitioners(
            Collection<FhirAppointmentSummary> appointments, FhirCallContext callContext) {
        Set<String> practitionerIds = new LinkedHashSet<>();
        for (FhirAppointmentSummary appointment : appointments) {
            String id = appointment.practitionerId();
            if (id != null && !id.isBlank()) {
                practitionerIds.add(id);
            }
        }
        if (practitionerIds.isEmpty()) {
            return PractitionerDirectory.empty();
        }

        return callScope.run("practitioners", scope -> {
            List<PractitionerTasks> tasks = practitionerIds.stream()
                    .map(id -> new PractitionerTasks(
                            id,
                            scope.fork(() -> outpatientGateway.fetchPractitioner(id, callContext)),
                            scope.fork(() -> outpatientGateway.fetchPractitionerRoles(id, callContext))))
                    .toList();
            scope.join();

            Map<String, FhirPractitionerDetails> practitioners = new LinkedHashMap<>();
            Map<String, List<FhirPractitionerRoleDetails>> roles = new LinkedHashMap<>();
            for (PractitionerTasks task : tasks) {
                task.practitioner().get().ifPresent(details -> practitioners.put(task.practitionerId(), details));
                roles.put(task.practitionerId(), task.roles().get());
            }
            return new PractitionerDirectory(practitioners, roles);
        });
    }

    /**
     * Deduplicates location IDs across {@code appointments} and concurrently fetches each
     * {@code Location} resource.
     *
     * <p><strong>Data Provenance:</strong> Concurrent FHIR R4 {@code GET /Location/{id}} reads via
     * {@link FhirOutpatientGateway}. HTTP {@code 404} responses are omitted from the returned map.
     *
     * <p><strong>Preconditions:</strong> {@code callContext} must come from server-side
     * authenticated session state.
     *
     * @param appointments appointments whose referenced locations should be resolved
     * @param callContext immutable per-call routing and authorization context
     * @return immutable map of FHIR {@code Location.id} to details, or {@link Map#of()} if no
     *     non-blank location IDs are present
     * @throws FhirUnauthorizedException if any subtask returns HTTP {@code 401}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirDataUnavailableException on non-{@code 401} FHIR failures, timeout, or
     *     interruption
     */
    public Map<String, FhirLocationDetails> fetchLocations(
            Collection<FhirAppointmentSummary> appointments, FhirCallContext callContext) {
        Set<String> locationIds = new LinkedHashSet<>();
        for (FhirAppointmentSummary appointment : appointments) {
            String id = appointment.locationId();
            if (id != null && !id.isBlank()) {
                locationIds.add(id);
            }
        }
        if (locationIds.isEmpty()) {
            return Map.of();
        }

        return callScope.run("locations", scope -> {
            Map<String, StructuredTaskScope.Subtask<Optional<FhirLocationDetails>>> tasks = new LinkedHashMap<>();
            for (String locationId : locationIds) {
                tasks.put(locationId, scope.fork(() -> outpatientGateway.fetchLocation(locationId, callContext)));
            }
            scope.join();

            Map<String, FhirLocationDetails> locations = new LinkedHashMap<>();
            tasks.forEach((id, task) -> task.get().ifPresent(loc -> locations.put(id, loc)));
            return Map.copyOf(locations);
        });
    }

    /**
     * Executes the shared upcoming clinic visit and conditional active-referral resolution pipeline
     * for a single {@code appointment} service category.
     *
     * <p><strong>Data Provenance:</strong> Executes live FHIR R4 reads via
     * {@link FhirOutpatientGateway}: {@code GET /Appointment} ({@code service-category=appointment}
     * with default active statuses {@code booked,arrived,checked-in}), deduplicated
     * {@code GET /Practitioner/{id}} and {@code GET /PractitionerRole?practitioner={id}}, and
     * deduplicated {@code GET /Location/{id}} with post-location re-filtering or conditional
     * {@code GET /ServiceRequest?patient={id}&status=active} when no upcoming visits remain.
     * Performs zero PostgreSQL reads or writes.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code callContext} must come
     * from server-side authenticated session state (never client request parameters). {@code now}
     * must come from an injectable UTC clock.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param clinicToday inclusive start date filter in the clinic timezone
     * @param now current cutoff instant for filtering ongoing/future appointments
     * @param classifier domain classifier controlling inclusion, exclusion, specialty label, and
     *     telehealth matching
     * @param fallbackTeamName domain-specific clinician fallback when FHIR names are blank
     * @return immutable {@link FhirUpcomingVisitResolution} with upcoming visits ordered
     *     earliest-first by start instant
     * @throws FhirUnauthorizedException if any FHIR read returns HTTP {@code 401}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirDataUnavailableException on non-{@code 401} FHIR failures, timeout, or
     *     interruption
     */
    public FhirUpcomingVisitResolution loadUpcomingVisitsAndReferral(
            String fhirPatientId,
            FhirCallContext callContext,
            LocalDate clinicToday,
            Instant now,
            FhirVisitClassifier classifier,
            String fallbackTeamName) {
        List<FhirAppointmentSummary> rawAppointments = callScope.runSingle(
                "appointments-appointment",
                () -> outpatientGateway.fetchAppointments(fhirPatientId, callContext, "appointment", clinicToday));
        List<FhirAppointmentSummary> upcomingCandidates = FhirAppointments.filterAndSortUpcoming(rawAppointments, now);
        PractitionerDirectory practitioners = fetchPractitioners(upcomingCandidates, callContext);
        List<FhirAppointmentSummary> preMatchedVisits = upcomingCandidates.stream()
                .filter(appt -> classifier.matchesAppointment(
                        appt, practitioners.practitionerFor(appt), practitioners.rolesFor(appt), null))
                .toList();
        return enrichUpcomingVisitsAndReferral(
                fhirPatientId, callContext, preMatchedVisits, practitioners, classifier, fallbackTeamName);
    }

    /**
     * Fetches {@code Location} resources, re-filters matched upcoming appointments, falls back to
     * active {@code ServiceRequest} referrals when no visits remain, and maps the result into
     * domain-neutral DTOs.
     *
     * <p><strong>Data Provenance:</strong> Executes live FHIR R4 reads via
     * {@link FhirOutpatientGateway}: deduplicated {@code GET /Location/{id}} when
     * {@code preMatchedUpcomingAppointments} is non-empty, and
     * {@code GET /ServiceRequest?patient={id}&status=active} strictly when zero matched upcoming
     * visits remain after location re-filtering. Performs zero PostgreSQL reads or writes.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code callContext} must come
     * from server-side authenticated session state. Appointments in
     * {@code preMatchedUpcomingAppointments} must have non-null start instants and already be
     * filtered against {@code practitioners} without location details.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param preMatchedUpcomingAppointments upcoming appointments matched against practitioner and
     *     role details prior to location enrichment
     * @param practitioners deduplicated practitioner and role directory
     * @param classifier domain classifier controlling inclusion, exclusion, specialty label, and
     *     telehealth matching
     * @param fallbackTeamName domain-specific clinician fallback when FHIR names are blank
     * @return immutable {@link FhirUpcomingVisitResolution} with upcoming visits ordered
     *     earliest-first by start instant
     * @throws FhirUnauthorizedException if any FHIR read returns HTTP {@code 401}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirDataUnavailableException on non-{@code 401} FHIR failures, timeout, or
     *     interruption
     */
    public FhirUpcomingVisitResolution enrichUpcomingVisitsAndReferral(
            String fhirPatientId,
            FhirCallContext callContext,
            List<FhirAppointmentSummary> preMatchedUpcomingAppointments,
            PractitionerDirectory practitioners,
            FhirVisitClassifier classifier,
            String fallbackTeamName) {
        Map<String, FhirLocationDetails> locations = Map.of();
        List<FhirAppointmentSummary> matchedVisits = preMatchedUpcomingAppointments;
        if (!preMatchedUpcomingAppointments.isEmpty()) {
            locations = fetchLocations(preMatchedUpcomingAppointments, callContext);
            Map<String, FhirLocationDetails> resolvedLocations = locations;
            matchedVisits = preMatchedUpcomingAppointments.stream()
                    .filter(appt -> classifier.matchesAppointment(
                            appt,
                            practitioners.practitionerFor(appt),
                            practitioners.rolesFor(appt),
                            FhirAppointments.locationFor(appt, resolvedLocations)))
                    .toList();
        }

        FhirResolvedActiveReferral activeReferral = null;
        if (matchedVisits.isEmpty()) {
            FhirReferralSummary referral = FhirAppointments.selectNewestActiveReferral(
                    fetchActiveReferrals(fhirPatientId, callContext), classifier::matchesReferral);
            if (referral != null) {
                activeReferral = FhirAppointments.toResolvedActiveReferral(referral);
            }
        }

        Map<String, FhirLocationDetails> resolvedLocations = locations;
        List<FhirResolvedUpcomingVisit> resolvedVisits = matchedVisits.stream()
                .sorted(Comparator.comparing(FhirAppointments::requireStart))
                .map(appt -> FhirAppointments.toResolvedUpcomingVisit(
                        appt,
                        practitioners.practitionerFor(appt),
                        practitioners.rolesFor(appt),
                        FhirAppointments.locationFor(appt, resolvedLocations),
                        classifier,
                        fallbackTeamName))
                .toList();

        return new FhirUpcomingVisitResolution(resolvedVisits, activeReferral);
    }

    /**
     * Fetches active {@code ServiceRequest} referrals for the patient inside a timeout-bounded
     * scope.
     *
     * <p><strong>Data Provenance:</strong> FHIR R4
     * {@code GET /ServiceRequest?patient={id}&status=active} via {@link FhirOutpatientGateway}.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code callContext} must come
     * from server-side authenticated session state.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return active referral summaries
     * @throws FhirUnauthorizedException if upstream FHIR returns HTTP {@code 401}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws FhirDataUnavailableException on non-{@code 401} FHIR failures, timeout, or
     *     interruption
     */
    public List<FhirReferralSummary> fetchActiveReferrals(String fhirPatientId, FhirCallContext callContext) {
        return callScope.runSingle(
                "referrals", () -> outpatientGateway.fetchActiveReferrals(fhirPatientId, callContext));
    }

    private record PractitionerTasks(
            String practitionerId,
            StructuredTaskScope.Subtask<Optional<FhirPractitionerDetails>> practitioner,
            StructuredTaskScope.Subtask<List<FhirPractitionerRoleDetails>> roles) {}
}
