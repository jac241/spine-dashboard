package edu.jefferson.spine.physicaltherapy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain representation of a matched upcoming or completed Physical Therapy session with raw
 * typed instants, clinic-local visit date, provenance metadata, and optional patient-reported
 * modality and symptom relief rating.
 *
 * <p><strong>Data Provenance:</strong> Upcoming and {@link PhysicalTherapySessionSource#EPIC} completed entries
 * are assembled per request from live Epic FHIR R4 (or loopback demo HAPI FHIR R4)
 * {@code Appointment}, {@code Practitioner}, {@code PractitionerRole}, and {@code Location}
 * resources, overlaid with locally stored relief ratings from PostgreSQL table
 * {@code physical_therapy_epic_session_ratings}. {@link PhysicalTherapySessionSource#MANUAL} entries originate solely from
 * local PostgreSQL table {@code physical_therapy_manual_sessions}. Contains zero UI formatting or URLs.
 *
 * @param source authoritative provenance ({@link PhysicalTherapySessionSource#EPIC} or
 *     {@link PhysicalTherapySessionSource#MANUAL})
 * @param manualSessionId local UUID primary key in {@code physical_therapy_manual_sessions}, or {@code null} for
 *     Epic sessions
 * @param fhirAppointmentId FHIR {@code Appointment.id}, or {@code null} for manual sessions
 * @param status normalized lowercase status (e.g., {@code booked}, {@code fulfilled},
 *     {@code manual})
 * @param visitNumber reverse-chronological session number ({@code Visit #N} down to
 *     {@code Visit #1}) across merged completed sessions, or {@code null} for upcoming visits
 * @param completed {@code true} for completed Epic ({@code fulfilled}) and all manual sessions
 * @param visitDate clinic-local calendar date used for merged chronological sorting and edit
 *     defaults
 * @param start session start instant (or start-of-day in clinic timezone for manual sessions)
 * @param end optional session end instant, if provided by FHIR
 * @param modality patient-selected {@link PhysicalTherapyModality} for manual sessions, or {@code null} for Epic
 *     sessions
 * @param clinicianName resolved therapist/clinician display name, or {@code null} when a manual
 *     session omits the optional therapist
 * @param clinicianRoleOrSpecialty resolved role/specialty label, if available
 * @param clinicName clinic or department display name, if available
 * @param streetAddress raw street address line(s) from FHIR {@code Location.address}, if present
 * @param formattedAddress raw formatted mailing address from FHIR {@code Location.address}, if
 *     present
 * @param clinicPhone raw clinic telephone number from FHIR {@code Location.telecom}, if present
 * @param visitSummary optional visit type or description (for manual sessions, defaults to modality
 *     label)
 * @param telehealth {@code true} when telehealth/video indicators are detected
 * @param reliefRating patient-reported {@link PhysicalTherapyReliefRating}, or {@code null} when unrated
 */
public record PhysicalTherapySession(
        PhysicalTherapySessionSource source,
        @Nullable UUID manualSessionId,
        @Nullable String fhirAppointmentId,
        String status,
        @Nullable Integer visitNumber,
        boolean completed,
        LocalDate visitDate,
        Instant start,
        @Nullable Instant end,
        @Nullable PhysicalTherapyModality modality,
        @Nullable String clinicianName,
        @Nullable String clinicianRoleOrSpecialty,
        @Nullable String clinicName,
        @Nullable String streetAddress,
        @Nullable String formattedAddress,
        @Nullable String clinicPhone,
        @Nullable String visitSummary,
        boolean telehealth,
        @Nullable PhysicalTherapyReliefRating reliefRating) {}
