package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.physicaltherapy.PhysicalTherapyModality;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyReliefOutcome;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapySessionSource;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Immutable view model for a single upcoming or completed Physical Therapy session card (Epic or
 * manual).
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PhysicalTherapyPresenter} from
 * pure domain {@code PhysicalTherapySession} records returned by {@code PhysicalTherapyService}. Upcoming and
 * {@link PhysicalTherapySessionSource#EPIC} completed visits reflect live Epic FHIR R4 (or loopback demo HAPI
 * FHIR R4) resources overlaid with locally saved relief ratings from
 * {@code physical_therapy_epic_session_ratings}. {@link PhysicalTherapySessionSource#MANUAL} cards originate solely from local
 * PostgreSQL table {@code physical_therapy_manual_sessions}.
 *
 * @param source authoritative provenance ({@link PhysicalTherapySessionSource#EPIC} or
 *     {@link PhysicalTherapySessionSource#MANUAL})
 * @param domId unique HTML element ID ({@code pt-card-manual-{uuid}} or
 *     {@code pt-card-epic-{fhirId}})
 * @param manualSessionId local UUID primary key for manual sessions, or {@code null} for Epic
 * @param fhirAppointmentId FHIR {@code Appointment.id} for Epic sessions, or {@code null} for
 *     manual
 * @param status normalized status ({@code booked}, {@code fulfilled}, {@code manual})
 * @param visitNumber reverse-chronological session number ({@code Visit #N} down to
 *     {@code Visit #1}) for completed sessions, or {@code null} for upcoming visits
 * @param completed {@code true} for completed Epic and all manual sessions
 * @param visitDate clinic-local visit date
 * @param formattedDateTime formatted start date/time (upcoming: {@code MMM d · h:mm a z}) or
 *     date (completed: {@code MMM d, yyyy}) in the configured clinic timezone
 * @param modality patient-selected {@link PhysicalTherapyModality} for manual sessions, or {@code null} for Epic
 * @param clinicianName resolved therapist/clinician display name, or {@code null} if omitted on a
 *     manual session
 * @param clinicianRoleOrSpecialty resolved role/specialty label, if available
 * @param clinicName clinic or department display name, if available
 * @param streetAddress plain-text printable clinic street/mailing address, if physical
 * @param clinicPhone plain-text clinic telephone number, if available
 * @param clinicPhoneHref dialable digits for a {@code tel:} link, if {@code clinicPhone} is present
 * @param visitSummary optional visit type or description (modality label for manual sessions)
 * @param telehealth {@code true} when telehealth/video indicators are detected
 * @param mapsUrl Google Maps link when a physical street address exists and visit is not telehealth
 * @param showPreCheckIn {@code true} only for upcoming {@code booked} visits
 * @param preCheckInUrl configured external MyChart PreCheck-In URL, or {@code null} for hint text
 * @param reliefOutcome saved {@link PhysicalTherapyReliefOutcome}, or {@code null} when unrated
 * @param reliefPercent saved numeric relief percentage, or {@code null} when unrated
 * @param reliefSummaryLabel formatted relief readout ({@code 40% better}, {@code 0% change},
 *     {@code Worse}), or {@code null} when unrated
 * @param ratingActionUrl singular nested {@code PUT .../rating} endpoint URL for completed cards
 * @param editUrl inline edit {@code GET .../edit} URL for manual cards, or {@code null} for Epic
 * @param deleteUrl hard-delete {@code DELETE ...} URL for manual cards, or {@code null} for Epic
 */
public record PhysicalTherapySessionCardView(
        PhysicalTherapySessionSource source,
        String domId,
        @Nullable UUID manualSessionId,
        @Nullable String fhirAppointmentId,
        String status,
        @Nullable Integer visitNumber,
        boolean completed,
        LocalDate visitDate,
        String formattedDateTime,
        @Nullable PhysicalTherapyModality modality,
        @Nullable String clinicianName,
        @Nullable String clinicianRoleOrSpecialty,
        @Nullable String clinicName,
        @Nullable String streetAddress,
        @Nullable String clinicPhone,
        @Nullable String clinicPhoneHref,
        @Nullable String visitSummary,
        boolean telehealth,
        @Nullable String mapsUrl,
        boolean showPreCheckIn,
        @Nullable String preCheckInUrl,
        @Nullable PhysicalTherapyReliefOutcome reliefOutcome,
        @Nullable Integer reliefPercent,
        @Nullable String reliefSummaryLabel,
        @Nullable String ratingActionUrl,
        @Nullable String editUrl,
        @Nullable String deleteUrl) {}
