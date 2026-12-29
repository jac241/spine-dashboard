package edu.jefferson.spine.fhir;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Domain-neutral representation of a matched upcoming FHIR clinic visit with raw typed instants and
 * unformatted clinic contact fields.
 *
 * <p><strong>Data Provenance:</strong> Assembled in memory by {@link FhirAppointmentLoader} and
 * {@link FhirAppointments} from live Epic FHIR R4 (or loopback demo HAPI FHIR R4)
 * {@code Appointment}, {@code Practitioner}, {@code PractitionerRole}, and {@code Location}
 * resources. Contains zero UI formatting, URLs, or MyChart portal configuration.
 *
 * @param fhirAppointmentId FHIR {@code Appointment.id}
 * @param status normalized FHIR appointment status (e.g., {@code booked}, {@code arrived},
 *     {@code checked-in})
 * @param start appointment start instant
 * @param end optional appointment end instant, if provided by FHIR
 * @param clinicianName resolved clinician display name (with actor display and fallback team name)
 * @param clinicianRoleOrSpecialty resolved role/specialty label, if available
 * @param clinicName clinic or department display name, if available
 * @param streetAddress raw street address line(s) from FHIR {@code Location.address}, if present
 * @param formattedAddress raw formatted mailing address from FHIR {@code Location.address}, if
 *     present
 * @param clinicPhone raw clinic telephone number from FHIR {@code Location.telecom}, if present
 * @param visitSummary optional visit type or description
 * @param telehealth {@code true} when telehealth/video indicators are detected
 */
public record FhirResolvedUpcomingVisit(
        String fhirAppointmentId,
        String status,
        Instant start,
        @Nullable Instant end,
        String clinicianName,
        @Nullable String clinicianRoleOrSpecialty,
        @Nullable String clinicName,
        @Nullable String streetAddress,
        @Nullable String formattedAddress,
        @Nullable String clinicPhone,
        @Nullable String visitSummary,
        boolean telehealth) {}
