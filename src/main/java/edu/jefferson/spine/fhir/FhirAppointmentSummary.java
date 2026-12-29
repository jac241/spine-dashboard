package edu.jefferson.spine.fhir;

import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Immutable summary of a FHIR R4 {@code Appointment} resource.
 *
 * <p><strong>Data Provenance:</strong> Mapped live from Epic FHIR R4
 * ({@code GET /Appointment?patient={id}&service-category=...}) or from the loopback demo HAPI FHIR
 * R4 server when {@code spine.demo.enabled=true}. Not persisted in PostgreSQL.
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

    public FhirAppointmentSummary {
        serviceCategories = List.copyOf(serviceCategories);
        serviceTypes = List.copyOf(serviceTypes);
        specialties = List.copyOf(specialties);
        reasons = List.copyOf(reasons);
    }

    static Builder builder(String fhirId, String status) {
        return new Builder(fhirId, status);
    }

    static final class Builder {

        private final String fhirId;
        private final String status;
        private @Nullable Instant start;
        private @Nullable Instant end;
        private @Nullable String description;
        private @Nullable String appointmentType;
        private List<String> serviceCategories = List.of();
        private List<String> serviceTypes = List.of();
        private List<String> specialties = List.of();
        private List<String> reasons = List.of();
        private @Nullable String practitionerId;
        private @Nullable String practitionerDisplay;
        private @Nullable String locationId;
        private @Nullable String locationDisplay;
        private boolean virtualIndicator;

        private Builder(String fhirId, String status) {
            this.fhirId = fhirId;
            this.status = status;
        }

        Builder start(@Nullable Instant start) {
            this.start = start;
            return this;
        }

        Builder end(@Nullable Instant end) {
            this.end = end;
            return this;
        }

        Builder description(@Nullable String description) {
            this.description = description;
            return this;
        }

        Builder appointmentType(@Nullable String appointmentType) {
            this.appointmentType = appointmentType;
            return this;
        }

        Builder serviceCategories(List<String> serviceCategories) {
            this.serviceCategories = serviceCategories;
            return this;
        }

        Builder serviceTypes(List<String> serviceTypes) {
            this.serviceTypes = serviceTypes;
            return this;
        }

        Builder specialties(List<String> specialties) {
            this.specialties = specialties;
            return this;
        }

        Builder reasons(List<String> reasons) {
            this.reasons = reasons;
            return this;
        }

        Builder practitionerId(@Nullable String practitionerId) {
            this.practitionerId = practitionerId;
            return this;
        }

        Builder practitionerDisplay(@Nullable String practitionerDisplay) {
            this.practitionerDisplay = practitionerDisplay;
            return this;
        }

        Builder locationId(@Nullable String locationId) {
            this.locationId = locationId;
            return this;
        }

        Builder locationDisplay(@Nullable String locationDisplay) {
            this.locationDisplay = locationDisplay;
            return this;
        }

        Builder virtualIndicator(boolean virtualIndicator) {
            this.virtualIndicator = virtualIndicator;
            return this;
        }

        FhirAppointmentSummary build() {
            return new FhirAppointmentSummary(
                    fhirId,
                    status,
                    start,
                    end,
                    description,
                    appointmentType,
                    serviceCategories,
                    serviceTypes,
                    specialties,
                    reasons,
                    practitionerId,
                    practitionerDisplay,
                    locationId,
                    locationDisplay,
                    virtualIndicator);
        }
    }
}
