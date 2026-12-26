package edu.jefferson.spine.fhir;

import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable summary of a FHIR R4 {@code Appointment} resource.
 *
 * <p><strong>Data Provenance:</strong> Mapped live from Epic FHIR R4
 * ({@code GET /Appointment?patient={id}&service-category=...}) in {@code !mock} profiles, or from
 * synthetic local fixtures under {@code dev,mock}. Not persisted in PostgreSQL.
 *
 * @param fhirId FHIR {@code Appointment.id}
 * @param status lowercase/normalized FHIR {@code Appointment.status} (e.g., {@code booked})
 * @param start scheduled start instant, or {@code null} if omitted
 * @param end scheduled end instant, or {@code null} if omitted
 * @param description optional appointment description
 * @param appointmentType optional {@code Appointment.appointmentType} display/text
 * @param serviceCategories {@code Appointment.serviceCategory} display/text/code values
 * @param serviceTypes {@code Appointment.serviceType} display/text/code values
 * @param specialties {@code Appointment.specialty} display/text/code values
 * @param reasons {@code Appointment.reasonCode} display/text/code values
 * @param practitionerId extracted FHIR {@code Practitioner.id} from {@code participant}, if any
 * @param practitionerDisplay display text from the practitioner participant actor, if any
 * @param locationId extracted FHIR {@code Location.id} from {@code participant}, if any
 * @param locationDisplay display text from the location participant actor, if any
 * @param virtualIndicator {@code true} when structured FHIR fields indicate a video/virtual visit
 */
public record FhirAppointmentSummary(
        String fhirId,
        String status,
        @Nullable Instant start,
        @Nullable Instant end,
        @Nullable String description,
        @Nullable String appointmentType,
        List<String> serviceCategories,
        List<String> serviceTypes,
        List<String> specialties,
        List<String> reasons,
        @Nullable String practitionerId,
        @Nullable String practitionerDisplay,
        @Nullable String locationId,
        @Nullable String locationDisplay,
        boolean virtualIndicator) {

    /**
     * Defensive copy constructor ensuring all collection components are immutable.
     */
    public FhirAppointmentSummary {
        serviceCategories = List.copyOf(serviceCategories);
        serviceTypes = List.copyOf(serviceTypes);
        specialties = List.copyOf(specialties);
        reasons = List.copyOf(reasons);
    }
}
