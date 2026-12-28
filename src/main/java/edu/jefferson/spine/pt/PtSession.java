package edu.jefferson.spine.pt;

import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain representation of a matched upcoming or completed Physical Therapy session with raw
 * typed instants and unformatted clinic contact fields.
 *
 * <p><strong>Data Provenance:</strong> Assembled per request by {@link PhysicalTherapyService} from
 * live Epic FHIR R4 (or loopback demo HAPI FHIR R4) {@code Appointment}, {@code Practitioner},
 * {@code PractitionerRole}, and {@code Location} resources. Contains zero UI formatting, URLs, or
 * fabricated clinical relief percentages.
 *
 * @param fhirAppointmentId FHIR {@code Appointment.id}
 * @param status normalized lowercase FHIR appointment status (e.g., {@code booked},
 *     {@code fulfilled})
 * @param visitNumber reverse-chronological session number ({@code Visit #N} down to
 *     {@code Visit #1}) for completed sessions, or {@code null} for upcoming visits
 * @param completed {@code true} when status is {@code fulfilled}
 * @param start session start instant
 * @param end optional session end instant, if provided by FHIR
 * @param clinicianName resolved therapist/clinician display name (with {@code actor.display}
 *     fallback)
 * @param clinicianRoleOrSpecialty resolved role/specialty label, if available
 * @param clinicName clinic or department display name, if available
 * @param streetAddress raw street address line(s) from FHIR {@code Location.address}, if present
 * @param formattedAddress raw formatted mailing address from FHIR {@code Location.address}, if
 *     present
 * @param clinicPhone raw clinic telephone number from FHIR {@code Location.telecom}, if present
 * @param visitSummary optional visit type or description
 * @param telehealth {@code true} when telehealth/video indicators are detected
 */
public record PtSession(
        String fhirAppointmentId,
        String status,
        @Nullable Integer visitNumber,
        boolean completed,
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
