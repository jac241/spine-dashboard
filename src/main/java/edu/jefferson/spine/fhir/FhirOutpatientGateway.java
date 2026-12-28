package edu.jefferson.spine.fhir;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Narrow five-method infrastructure gateway isolating outbound FHIR R4 outpatient reads from
 * classification, concurrency orchestration, and web controllers.
 *
 * <p><strong>Data Provenance:</strong> Reads live from Epic FHIR R4 API endpoints
 * ({@code Appointment}, {@code Practitioner}, {@code PractitionerRole}, {@code Location},
 * {@code ServiceRequest}) for {@link FhirDataSource#EPIC} sessions, or returns seeded synthetic
 * fixtures for {@link FhirDataSource#DEMO} sessions when {@code spine.demo.enabled=true}. None of
 * these resources are persisted locally in PostgreSQL.
 */
public interface FhirOutpatientGateway {

    /**
     * Searches patient appointments for the specified {@code service-category} starting on or after
     * {@code fromDate}.
     *
     * <p><strong>Data Provenance:</strong> Live Epic FHIR R4
     * {@code GET /Appointment?patient={id}&service-category={serviceCategory}&status=booked,arrived,checked-in&date=ge{fromDate}}
     * for {@link FhirDataSource#EPIC} (or seeded fixtures for {@link FhirDataSource#DEMO}).
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId}, {@code bearerToken}, and
     * {@code serviceCategory} must be non-blank; {@code bearerToken} must carry
     * {@code patient/Appointment.read} scope on Epic sessions.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param bearerToken server-side OAuth2 bearer token (never logged)
     * @param serviceCategory FHIR service-category code (e.g., {@code appointment} or {@code surgery})
     * @param fromDate inclusive start date filter formatted in the clinic timezone
     * @return extracted appointment summaries, ignoring any {@code OperationOutcome} bundle entries
     * @throws FhirUnauthorizedException when Epic returns HTTP {@code 401 Unauthorized}
     */
    List<FhirAppointmentSummary> fetchAppointments(
            String fhirPatientId, String bearerToken, String serviceCategory, LocalDate fromDate);

    /**
     * Reads a single FHIR R4 {@code Practitioner} resource by ID.
     *
     * <p><strong>Data Provenance:</strong> Live Epic FHIR R4 {@code GET /Practitioner/{id}} for
     * {@link FhirDataSource#EPIC} (or seeded fixtures for {@link FhirDataSource#DEMO}).
     *
     * <p><strong>Preconditions:</strong> {@code practitionerId} and {@code bearerToken} must be
     * non-blank; {@code bearerToken} must carry {@code patient/Practitioner.read} on Epic sessions.
     *
     * @param practitionerId FHIR {@code Practitioner.id}
     * @param bearerToken server-side OAuth2 bearer token (never logged)
     * @return practitioner details, or {@link Optional#empty()} if Epic responds with HTTP {@code 404}
     * @throws FhirUnauthorizedException when Epic returns HTTP {@code 401 Unauthorized}
     */
    Optional<FhirPractitionerDetails> fetchPractitioner(String practitionerId, String bearerToken);

    /**
     * Searches FHIR R4 {@code PractitionerRole} records for a practitioner ID.
     *
     * <p><strong>Data Provenance:</strong> Live Epic FHIR R4
     * {@code GET /PractitionerRole?practitioner={id}} for {@link FhirDataSource#EPIC} (or seeded
     * fixtures for {@link FhirDataSource#DEMO}).
     *
     * <p><strong>Preconditions:</strong> {@code practitionerId} and {@code bearerToken} must be
     * non-blank; {@code bearerToken} must carry {@code patient/PractitionerRole.read} on Epic
     * sessions.
     *
     * @param practitionerId FHIR {@code Practitioner.id}
     * @param bearerToken server-side OAuth2 bearer token (never logged)
     * @return practitioner role entries, ignoring any {@code OperationOutcome} bundle entries
     * @throws FhirUnauthorizedException when Epic returns HTTP {@code 401 Unauthorized}
     */
    List<FhirPractitionerRoleDetails> fetchPractitionerRoles(String practitionerId, String bearerToken);

    /**
     * Reads a single FHIR R4 {@code Location} resource by ID.
     *
     * <p><strong>Data Provenance:</strong> Live Epic FHIR R4 {@code GET /Location/{id}} for
     * {@link FhirDataSource#EPIC} (or seeded fixtures for {@link FhirDataSource#DEMO}).
     *
     * <p><strong>Preconditions:</strong> {@code locationId} and {@code bearerToken} must be
     * non-blank; {@code bearerToken} must carry {@code patient/Location.read} on Epic sessions.
     *
     * @param locationId FHIR {@code Location.id}
     * @param bearerToken server-side OAuth2 bearer token (never logged)
     * @return location details, or {@link Optional#empty()} if Epic responds with HTTP {@code 404}
     * @throws FhirUnauthorizedException when Epic returns HTTP {@code 401 Unauthorized}
     */
    Optional<FhirLocationDetails> fetchLocation(String locationId, String bearerToken);

    /**
     * Searches active FHIR R4 {@code ServiceRequest} referrals for a patient.
     *
     * <p><strong>Data Provenance:</strong> Live Epic FHIR R4
     * {@code GET /ServiceRequest?patient={id}&status=active} for {@link FhirDataSource#EPIC} (or
     * seeded fixtures for {@link FhirDataSource#DEMO}).
     *
     * <p><strong>Preconditions:</strong> {@code fhirPatientId} and {@code bearerToken} must be
     * non-blank; {@code bearerToken} must carry {@code patient/ServiceRequest.read} on Epic
     * sessions.
     *
     * @param fhirPatientId server-resolved FHIR {@code Patient.id}
     * @param bearerToken server-side OAuth2 bearer token (never logged)
     * @return active referral summaries, ignoring any {@code OperationOutcome} bundle entries
     * @throws FhirUnauthorizedException when Epic returns HTTP {@code 401 Unauthorized}
     */
    List<FhirReferralSummary> fetchActiveReferrals(String fhirPatientId, String bearerToken);
}
