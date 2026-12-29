package edu.jefferson.spine.physicaltherapy;

import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain autocomplete suggestion representing a previously visited Physical Therapy clinic
 * derived in-memory without a dedicated {@code pt_locations} table.
 *
 * <p><strong>Data Provenance:</strong> Computed per request by {@link PhysicalTherapyService} from
 * live Epic FHIR R4 (or loopback demo HAPI FHIR R4) PT {@code Appointment}/{@code Location} reads
 * merged with local PostgreSQL {@code physical_therapy_manual_sessions} rows within the lookback window. When a
 * normalized clinic name appears in both sources, {@link PhysicalTherapySessionSource#EPIC} wins so the Epic
 * badge and street address are preserved.
 *
 * @param clinicName display name of the PT clinic or department
 * @param streetAddress formatted street address from FHIR {@code Location} for physical Epic
 *     clinics, or {@code null} for telehealth or manual-only entries
 * @param lastTherapistName most recent non-blank therapist/provider name associated with this
 *     clinic, or {@code null} when unavailable
 * @param lastVisitDate clinic-local date of the most recent visit at this clinic
 * @param source winning provenance source ({@link PhysicalTherapySessionSource#EPIC} preferred over
 *     {@link PhysicalTherapySessionSource#MANUAL})
 */
public record PhysicalTherapyLocationSuggestion(
        String clinicName,
        @Nullable String streetAddress,
        @Nullable String lastTherapistName,
        LocalDate lastVisitDate,
        PhysicalTherapySessionSource source) {}
