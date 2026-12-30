package edu.jefferson.spine.painmanagement;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain representation of a single Pain Management or PM&amp;R clinic visit, either synced
 * read-only from Epic FHIR R4 or logged manually by the patient in PostgreSQL.
 *
 * <p><strong>Data Provenance:</strong> Assembled transiently by {@link PainVisitService} from
 * either live Epic FHIR R4 (or loopback demo HAPI FHIR R4) {@code Appointment},
 * {@code Practitioner}, {@code PractitionerRole}, and {@code Location} resources
 * ({@link PainVisitSource#EPIC}) or local PostgreSQL table {@code pain_management_manual_visits}
 * ({@link PainVisitSource#MANUAL}). Contains zero UI formatting, URLs, or MyChart portal
 * configuration.
 *
 * @param source authoritative provenance ({@link PainVisitSource#EPIC} or
 *     {@link PainVisitSource#MANUAL})
 * @param manualVisitId local {@code pain_management_manual_visits.id} UUID for manual visits, or
 *     {@code null} for Epic visits
 * @param fhirAppointmentId FHIR {@code Appointment.id} for Epic visits, or {@code null} for manual
 *     visits
 * @param status normalized FHIR appointment status (for example, {@code booked}, {@code arrived},
 *     {@code checked-in}) or {@code "manual"} for outside visits
 * @param visitDate clinic-local calendar date of the visit
 * @param visitTime optional clinic-local time for timed visits, or {@code null} for timeless manual
 *     visits
 * @param start appointment start instant for Epic and timed manual visits, or {@code null} for
 *     timeless manual visits (so no clock time is fabricated)
 * @param end optional appointment end instant for Epic visits, or {@code null}
 * @param clinicianName resolved clinician/specialist display name (Epic falls back to the team
 *     label; manual visits leave {@code null} when omitted)
 * @param clinicianRoleOrSpecialty resolved role/specialty label for Epic visits, if available
 * @param clinicName clinic or department display name, if available
 * @param streetAddress raw street address line(s) from FHIR {@code Location.address}, if present
 * @param formattedAddress raw formatted mailing address from FHIR {@code Location.address}, if
 *     present
 * @param clinicPhone raw clinic telephone number from FHIR {@code Location.telecom}, if present
 * @param visitSummary optional visit type/description (Epic) or visit focus/notes (manual)
 * @param telehealth {@code true} when telehealth/video indicators are detected
 */
public record PainVisit(
        PainVisitSource source,
        @Nullable UUID manualVisitId,
        @Nullable String fhirAppointmentId,
        String status,
        LocalDate visitDate,
        @Nullable LocalTime visitTime,
        @Nullable Instant start,
        @Nullable Instant end,
        @Nullable String clinicianName,
        @Nullable String clinicianRoleOrSpecialty,
        @Nullable String clinicName,
        @Nullable String streetAddress,
        @Nullable String formattedAddress,
        @Nullable String clinicPhone,
        @Nullable String visitSummary,
        boolean telehealth) {}
