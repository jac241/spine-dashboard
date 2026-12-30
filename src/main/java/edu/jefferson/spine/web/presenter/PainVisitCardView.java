package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.painmanagement.PainVisitSource;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Immutable view model for a single Pain Management or PM&amp;R visit card (upcoming Epic, upcoming
 * outside log, or past outside log).
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PainManagementPresenter} from
 * pure domain {@code PainVisit} records returned by {@code PainVisitService} (live Epic FHIR R4 or
 * loopback demo HAPI FHIR R4 {@code Appointment}/{@code Practitioner}/{@code PractitionerRole}/
 * {@code Location} resources for {@link PainVisitSource#EPIC}, or local PostgreSQL table
 * {@code pain_management_manual_visits} for {@link PainVisitSource#MANUAL}), formatted using
 * {@link ClinicalDisplayFormatter} and {@code spine.mychart.portal-url}.
 *
 * @param source authoritative provenance ({@link PainVisitSource#EPIC} or
 *     {@link PainVisitSource#MANUAL})
 * @param domId unique HTML element ID used for HTMX inline edit targeting
 * @param fhirAppointmentId FHIR {@code Appointment.id} for Epic visits, or {@code null}
 * @param manualVisitId local {@code pain_management_manual_visits.id} UUID for manual visits, or
 *     {@code null}
 * @param status normalized FHIR appointment status or {@code "manual"}
 * @param formattedDateTime formatted visit date (and time when known) in the clinic timezone
 * @param clinicianName resolved clinician/specialist display name (omitted as {@code null} for
 *     manual visits without a specialist)
 * @param clinicianRoleOrSpecialty resolved role/specialty label for Epic visits, if available
 * @param clinicName clinic or department display name, if available
 * @param streetAddress plain-text printable clinic street/mailing address, if physical Epic visit
 * @param clinicPhone plain-text clinic telephone number, if available
 * @param clinicPhoneHref dialable digits for a {@code tel:} link, if {@code clinicPhone} is present
 * @param visitSummary optional visit type/description (Epic) or visit focus/notes (manual)
 * @param telehealth {@code true} when telehealth/video indicators are detected
 * @param mapsUrl Google Maps link when a physical street address exists and visit is not telehealth
 * @param showPreCheckIn {@code true} only for booked Epic visits
 * @param preCheckInUrl configured external MyChart PreCheck-In URL, or {@code null} for hint text
 * @param editUrl relative HTMX inline edit URL for manual visits, or {@code null} for Epic visits
 * @param deleteUrl relative HTMX delete URL for manual visits, or {@code null} for Epic visits
 */
public record PainVisitCardView(
        PainVisitSource source,
        String domId,
        @Nullable String fhirAppointmentId,
        @Nullable UUID manualVisitId,
        String status,
        String formattedDateTime,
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
        @Nullable String editUrl,
        @Nullable String deleteUrl) {

    public boolean manualSource() {
        return source == PainVisitSource.MANUAL;
    }
}
