package edu.jefferson.spine.fhir;

import ca.uhn.fhir.rest.client.exceptions.FhirClientConnectionException;
import ca.uhn.fhir.rest.client.exceptions.NonFhirResponseException;
import ca.uhn.fhir.rest.server.exceptions.BaseServerResponseException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Narrow seven-method infrastructure gateway isolating outbound FHIR R4 outpatient reads from
 * classification, concurrency orchestration, and web controllers.
 *
 * <p><strong>Data Provenance:</strong> Reads from live Epic FHIR R4 API endpoints
 * ({@code Appointment}, {@code Practitioner}, {@code PractitionerRole}, {@code Location},
 * {@code ServiceRequest}, {@code Procedure}, {@code MedicationRequest}) for
 * {@link FhirDataSource#EPIC} contexts, or from the seeded loopback HAPI FHIR R4 demo server for
 * {@link FhirDataSource#DEMO} contexts when {@code spine.demo.enabled=true}. None of these
 * resources are persisted locally in PostgreSQL.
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
     * @throws BaseServerResponseException when upstream FHIR returns a non-{@code 401} HTTP error
     *     status (for example, HTTP {@code 500} or {@code 503})
     * @throws FhirClientConnectionException when a transport error or timeout occurs calling FHIR,
     *     or when HTTP {@code 200} returns malformed FHIR JSON that cannot be parsed
     * @throws NonFhirResponseException when upstream returns a non-FHIR payload (for example,
     *     HTTP {@code 200} HTML from a proxy/gateway error page)
     * @throws FhirDataUnavailableException when search or pagination returns an empty ({@code null}
     *     / HTTP {@code 204}) bundle, declares a {@code next} link with a missing/blank URL, or
     *     encounters a cyclic, interrupted, or over-limit {@code Bundle.link[relation="next"]} URL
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
     * @throws BaseServerResponseException when upstream FHIR returns a non-{@code 401} HTTP error
     *     status (for example, HTTP {@code 500} or {@code 503})
     * @throws FhirClientConnectionException when a transport error or timeout occurs calling FHIR,
     *     or when HTTP {@code 200} returns malformed FHIR JSON that cannot be parsed
     * @throws NonFhirResponseException when upstream returns a non-FHIR payload (for example,
     *     HTTP {@code 200} HTML from a proxy/gateway error page)
     * @throws FhirDataUnavailableException when search or pagination returns an empty ({@code null}
     *     / HTTP {@code 204}) bundle, declares a {@code next} link with a missing/blank URL, or
     *     encounters a cyclic, interrupted, or over-limit {@code Bundle.link[relation="next"]} URL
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
     * @throws BaseServerResponseException when upstream FHIR returns a non-{@code 401} HTTP error
     *     status other than HTTP {@code 404}
     * @throws FhirClientConnectionException when a transport error or timeout occurs calling FHIR,
     *     or when HTTP {@code 200} returns malformed FHIR JSON that cannot be parsed
     * @throws NonFhirResponseException when upstream returns a non-FHIR payload (for example,
     *     HTTP {@code 200} HTML from a proxy/gateway error page)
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
     * @throws BaseServerResponseException when upstream FHIR returns a non-{@code 401} HTTP error
     *     status (for example, HTTP {@code 500} or {@code 503})
     * @throws FhirClientConnectionException when a transport error or timeout occurs calling FHIR,
     *     or when HTTP {@code 200} returns malformed FHIR JSON that cannot be parsed
     * @throws NonFhirResponseException when upstream returns a non-FHIR payload (for example,
     *     HTTP {@code 200} HTML from a proxy/gateway error page)
     * @throws FhirDataUnavailableException when search or pagination returns an empty ({@code null}
     *     / HTTP {@code 204}) bundle, declares a {@code next} link with a missing/blank URL, or
     *     encounters a cyclic, interrupted, or over-limit {@code Bundle.link[relation="next"]} URL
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
     * @throws BaseServerResponseException when upstream FHIR returns a non-{@code 401} HTTP error
     *     status other than HTTP {@code 404}
     * @throws FhirClientConnectionException when a transport error or timeout occurs calling FHIR,
     *     or when HTTP {@code 200} returns malformed FHIR JSON that cannot be parsed
     * @throws NonFhirResponseException when upstream returns a non-FHIR payload (for example,
     *     HTTP {@code 200} HTML from a proxy/gateway error page)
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
     * @throws BaseServerResponseException when upstream FHIR returns a non-{@code 401} HTTP error
     *     status (for example, HTTP {@code 500} or {@code 503})
     * @throws FhirClientConnectionException when a transport error or timeout occurs calling FHIR,
     *     or when HTTP {@code 200} returns malformed FHIR JSON that cannot be parsed
     * @throws NonFhirResponseException when upstream returns a non-FHIR payload (for example,
     *     HTTP {@code 200} HTML from a proxy/gateway error page)
     * @throws FhirDataUnavailableException when search or pagination returns an empty ({@code null}
     *     / HTTP {@code 204}) bundle, declares a {@code next} link with a missing/blank URL, or
     *     encounters a cyclic, interrupted, or over-limit {@code Bundle.link[relation="next"]} URL
     */
    List<FhirReferralSummary> fetchActiveReferrals(String fhirPatientId, FhirCallContext callContext);

    /**
     * Searches FHIR R4 {@code Procedure} records for a patient.
     *
     * <p><strong>Data Provenance:</strong> FHIR R4 {@code GET /Procedure?patient={id}} via
     * {@link FhirClientFactory}.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} must be non-blank;
     * {@link FhirDataSource#EPIC} contexts must carry {@code patient/Procedure.read} scope.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return procedure summaries, ignoring any {@code OperationOutcome} bundle entries
     * @throws FhirUnauthorizedException when upstream FHIR returns HTTP {@code 401 Unauthorized}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws BaseServerResponseException when upstream FHIR returns a non-{@code 401} HTTP error
     *     status (for example, HTTP {@code 500} or {@code 503})
     * @throws FhirClientConnectionException when a transport error or timeout occurs calling FHIR,
     *     or when HTTP {@code 200} returns malformed FHIR JSON that cannot be parsed
     * @throws NonFhirResponseException when upstream returns a non-FHIR payload (for example,
     *     HTTP {@code 200} HTML from a proxy/gateway error page)
     * @throws FhirDataUnavailableException when search or pagination returns an empty ({@code null}
     *     / HTTP {@code 204}) bundle, declares a {@code next} link with a missing/blank URL, or
     *     encounters a cyclic, interrupted, or over-limit {@code Bundle.link[relation="next"]} URL
     */
    List<FhirProcedureSummary> fetchProcedures(String fhirPatientId, FhirCallContext callContext);

    /**
     * Searches active {@code community} and {@code discharge} FHIR R4 {@code MedicationRequest}
     * records for a patient.
     *
     * <p><strong>Data Provenance:</strong> FHIR R4
     * {@code GET /MedicationRequest?patient={id}&status=active&category=community,discharge} via
     * {@link FhirClientFactory}. Resolves {@code #contained} {@code Medication} references in
     * memory without issuing follow-up {@code GET /Medication/{id}} reads. Never used to
     * auto-compute anticoagulant or pre-operative medication holds.
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} must be non-blank;
     * {@link FhirDataSource#EPIC} contexts must carry {@code patient/MedicationRequest.read} scope.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param callContext immutable per-call routing and authorization context
     * @return medication request summaries, ignoring {@code include}/{@code outcome} bundle entries
     * @throws FhirUnauthorizedException when upstream FHIR returns HTTP {@code 401 Unauthorized}
     * @throws IllegalStateException if {@link FhirDataSource#DEMO} is requested when
     *     {@code spine.demo.enabled=false}
     * @throws BaseServerResponseException when upstream FHIR returns a non-{@code 401} HTTP error
     *     status (for example, HTTP {@code 500} or {@code 503})
     * @throws FhirClientConnectionException when a transport error or timeout occurs calling FHIR,
     *     or when HTTP {@code 200} returns malformed FHIR JSON that cannot be parsed
     * @throws NonFhirResponseException when upstream returns a non-FHIR payload (for example,
     *     HTTP {@code 200} HTML from a proxy/gateway error page)
     * @throws FhirDataUnavailableException when search or pagination returns an empty ({@code null}
     *     / HTTP {@code 204}) bundle, declares a {@code next} link with a missing/blank URL, or
     *     encounters a cyclic, interrupted, or over-limit {@code Bundle.link[relation="next"]} URL
     */
    List<FhirMedicationRequestSummary> fetchMedicationRequests(String fhirPatientId, FhirCallContext callContext);
}
