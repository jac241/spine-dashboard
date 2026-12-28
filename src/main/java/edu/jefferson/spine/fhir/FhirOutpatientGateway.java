package edu.jefferson.spine.fhir;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Narrow five-method infrastructure gateway isolating outbound FHIR R4 outpatient reads from
 * classification, concurrency orchestration, and web controllers.
 *
 * <p><strong>Data Provenance:</strong> Reads from live Epic FHIR R4 API endpoints
 * ({@code Appointment}, {@code Practitioner}, {@code PractitionerRole}, {@code Location},
 * {@code ServiceRequest}) for {@link FhirDataSource#EPIC} contexts, or from the seeded loopback
 * HAPI FHIR R4 demo server for {@link FhirDataSource#DEMO} contexts when
 * {@code spine.demo.enabled=true}. None of these resources are persisted locally in PostgreSQL.
 */
public interface FhirOutpatientGateway {

    /**
     * Searches active patient appointments ({@code booked,arrived,checked-in}) for the specified
     * {@code service-category} starting on or after {@code fromDate}.
     *
     * <p><strong>Data Provenance:</strong> FHIR R4
     * {@code GET /Appointment?patient={id}&service-category={serviceCategory}&status=booked,arrived,checked-in&date=ge{fromDate}}
     * via {@link FhirClientFactory}.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code serviceCategory} must be
     * non-blank; {@link FhirDataSource#EPIC} contexts must carry {@code patient/Appointment.read}
     * scope.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param serviceCategory FHIR service-category code (e.g., {@code appointment} or
     *     {@code surgery})
     * @param fromDate inclusive start date filter formatted in the clinic timezone
     * @return extracted appointment summaries, ignoring any {@code OperationOutcome} bundle entries
     * @throws FhirUnauthorizedException when upstream FHIR returns HTTP {@code 401 Unauthorized}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     */
    default List<FhirAppointmentSummary> fetchAppointments(
            String fhirPatientId, FhirCallContext callContext, String serviceCategory, LocalDate fromDate) {
        return fetchAppointments(
                fhirPatientId, callContext, serviceCategory, List.of("booked", "arrived", "checked-in"), fromDate);
    }

    /**
     * Searches patient appointments for the specified {@code service-category}, status codes, and
     * inclusive start date.
     *
     * <p><strong>Data Provenance:</strong> FHIR R4
     * {@code GET /Appointment?patient={id}&service-category={serviceCategory}&status={statuses}&date=ge{fromDate}}
     * via {@link FhirClientFactory}.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code serviceCategory} must be
     * non-blank; {@code statuses} must contain at least one non-blank FHIR appointment status code;
     * {@link FhirDataSource#EPIC} contexts must carry {@code patient/Appointment.read} scope.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @param serviceCategory FHIR service-category code (e.g., {@code appointment} or
     *     {@code surgery})
     * @param statuses non-empty collection of FHIR appointment status codes (for example,
     *     {@code booked, arrived, checked-in, fulfilled})
     * @param fromDate inclusive start date filter formatted in the clinic timezone
     * @return extracted appointment summaries, ignoring any {@code OperationOutcome} bundle entries
     * @throws IllegalArgumentException if {@code statuses} is empty or contains only blank values
     * @throws FhirUnauthorizedException when upstream FHIR returns HTTP {@code 401 Unauthorized}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     */
    List<FhirAppointmentSummary> fetchAppointments(
            String fhirPatientId,
            FhirCallContext callContext,
            String serviceCategory,
            Collection<String> statuses,
            LocalDate fromDate);

    /**
     * Reads a single FHIR R4 {@code Practitioner} resource by ID.
     *
     * <p><strong>Data Provenance:</strong> FHIR R4 {@code GET /Practitioner/{id}} via
     * {@link FhirClientFactory}.
     *
     * <p><strong>Preconditions:</strong> {@code practitionerId} must be non-blank;
     * {@link FhirDataSource#EPIC} contexts must carry {@code patient/Practitioner.read} scope.
     *
     * @param practitionerId FHIR {@code Practitioner.id}
     * @param callContext immutable per-call routing and authorization context
     * @return practitioner details, or {@link Optional#empty()} on HTTP {@code 404}
     * @throws FhirUnauthorizedException when upstream FHIR returns HTTP {@code 401 Unauthorized}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     */
    Optional<FhirPractitionerDetails> fetchPractitioner(String practitionerId, FhirCallContext callContext);

    /**
     * Searches FHIR R4 {@code PractitionerRole} records for a practitioner ID.
     *
     * <p><strong>Data Provenance:</strong> FHIR R4 {@code GET /PractitionerRole?practitioner={id}}
     * via {@link FhirClientFactory}.
     *
     * <p><strong>Preconditions:</strong> {@code practitionerId} must be non-blank;
     * {@link FhirDataSource#EPIC} contexts must carry {@code patient/PractitionerRole.read} scope.
     *
     * @param practitionerId FHIR {@code Practitioner.id}
     * @param callContext immutable per-call routing and authorization context
     * @return practitioner role entries, ignoring any {@code OperationOutcome} bundle entries
     * @throws FhirUnauthorizedException when upstream FHIR returns HTTP {@code 401 Unauthorized}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     */
    List<FhirPractitionerRoleDetails> fetchPractitionerRoles(String practitionerId, FhirCallContext callContext);

    /**
     * Reads a single FHIR R4 {@code Location} resource by ID.
     *
     * <p><strong>Data Provenance:</strong> FHIR R4 {@code GET /Location/{id}} via
     * {@link FhirClientFactory}.
     *
     * <p><strong>Preconditions:</strong> {@code locationId} must be non-blank;
     * {@link FhirDataSource#EPIC} contexts must carry {@code patient/Location.read} scope.
     *
     * @param locationId FHIR {@code Location.id}
     * @param callContext immutable per-call routing and authorization context
     * @return location details, or {@link Optional#empty()} on HTTP {@code 404}
     * @throws FhirUnauthorizedException when upstream FHIR returns HTTP {@code 401 Unauthorized}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     */
    Optional<FhirLocationDetails> fetchLocation(String locationId, FhirCallContext callContext);

    /**
     * Searches active FHIR R4 {@code ServiceRequest} referrals for a patient.
     *
     * <p><strong>Data Provenance:</strong> FHIR R4
     * {@code GET /ServiceRequest?patient={id}&status=active} via {@link FhirClientFactory}.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} must be non-blank;
     * {@link FhirDataSource#EPIC} contexts must carry {@code patient/ServiceRequest.read} scope.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return active referral summaries, ignoring any {@code OperationOutcome} bundle entries
     * @throws FhirUnauthorizedException when upstream FHIR returns HTTP {@code 401 Unauthorized}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     */
    List<FhirReferralSummary> fetchActiveReferrals(String fhirPatientId, FhirCallContext callContext);
}
