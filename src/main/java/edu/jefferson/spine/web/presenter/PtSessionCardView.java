package edu.jefferson.spine.web.presenter;

import org.jspecify.annotations.Nullable;

/**
 * Immutable view model for a single upcoming or completed Physical Therapy session card.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PhysicalTherapyPresenter} from
 * pure domain {@code PtSession} records returned by {@code PhysicalTherapyService} (live Epic FHIR
 * R4 or loopback demo HAPI FHIR R4 {@code Appointment}, {@code Practitioner},
 * {@code PractitionerRole}, and {@code Location} resources), formatted using
 * {@link ClinicalDisplayFormatter} and {@code spine.mychart.portal-url}. Contains zero fabricated
 * clinical relief percentages or ratings.
 *
 * @param fhirAppointmentId FHIR {@code Appointment.id}
 * @param status normalized FHIR appointment status (e.g., {@code booked}, {@code fulfilled})
 * @param visitNumber reverse-chronological session number ({@code Visit #N} down to
 *     {@code Visit #1}) for completed sessions, or {@code null} for upcoming visits
 * @param completed {@code true} when status is {@code fulfilled}
 * @param formattedDateTime formatted start date/time (upcoming: {@code MMM d · h:mm a z}) or
 *     date (completed: {@code MMM d, yyyy}) in the configured clinic timezone
 * @param clinicianName resolved therapist/clinician display name (with {@code actor.display}
 *     fallback)
 * @param clinicianRoleOrSpecialty resolved role/specialty label, if available
 * @param clinicName clinic or department display name, if available
 * @param streetAddress plain-text printable clinic street/mailing address, if physical
 * @param clinicPhone plain-text clinic telephone number, if available
 * @param clinicPhoneHref dialable digits for a {@code tel:} link, if {@code clinicPhone} is present
 * @param visitSummary optional visit type or description
 * @param telehealth {@code true} when telehealth/video indicators are detected
 * @param mapsUrl Google Maps link when a physical street address exists and visit is not telehealth
 * @param showPreCheckIn {@code true} only for upcoming {@code booked} visits
 * @param preCheckInUrl configured external MyChart PreCheck-In URL, or {@code null} for hint text
 */
public record PtSessionCardView(
        String fhirAppointmentId,
        String status,
        @Nullable Integer visitNumber,
        boolean completed,
        String formattedDateTime,
        String clinicianName,
        @Nullable String clinicianRoleOrSpecialty,
        @Nullable String clinicName,
        @Nullable String streetAddress,
        @Nullable String clinicPhone,
        @Nullable String clinicPhoneHref,
        @Nullable String visitSummary,
        boolean telehealth,
        @Nullable String mapsUrl,
        boolean showPreCheckIn,
        @Nullable String preCheckInUrl) {}
