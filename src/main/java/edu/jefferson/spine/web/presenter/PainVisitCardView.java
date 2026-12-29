package edu.jefferson.spine.web.presenter;

import org.jspecify.annotations.Nullable;

/**
 * Immutable view model for a single upcoming Pain Management or PM&amp;R visit card.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PainManagementPresenter} from
 * pure domain {@code PainVisit} records returned by {@code PainVisitService} (live Epic FHIR R4 or
 * loopback demo HAPI FHIR R4 {@code Appointment}, {@code Practitioner}, {@code PractitionerRole},
 * and {@code Location} resources), formatted using {@link ClinicalDisplayFormatter} and
 * {@code spine.mychart.portal-url}. Contains zero PostgreSQL data.
 *
 * @param fhirAppointmentId FHIR {@code Appointment.id}
 * @param status normalized FHIR appointment status (for example, {@code booked}, {@code arrived},
 *     {@code checked-in})
 * @param formattedDateTime appointment start date/time formatted in the configured clinic timezone
 * @param clinicianName resolved clinician display name (falling back to team label when blank)
 * @param clinicianRoleOrSpecialty resolved role/specialty label, if available
 * @param clinicName clinic or department display name, if available
 * @param streetAddress plain-text printable clinic street/mailing address, if physical
 * @param clinicPhone plain-text clinic telephone number, if available
 * @param clinicPhoneHref dialable digits for a {@code tel:} link, if {@code clinicPhone} is present
 * @param visitSummary optional visit type or description
 * @param telehealth {@code true} when telehealth/video indicators are detected
 * @param mapsUrl Google Maps link when a physical street address exists and visit is not telehealth
 * @param showPreCheckIn {@code true} only when status is {@code booked}
 * @param preCheckInUrl configured external MyChart PreCheck-In URL, or {@code null} for hint text
 */
public record PainVisitCardView(
        String fhirAppointmentId,
        String status,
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
