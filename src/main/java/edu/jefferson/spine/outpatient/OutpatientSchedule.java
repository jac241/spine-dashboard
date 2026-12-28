package edu.jefferson.spine.outpatient;

import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain aggregate representing a patient's upcoming outpatient spine schedule.
 *
 * <p><strong>Data Provenance:</strong> Assembled per request by {@link OutpatientCareService} from
 * live Epic FHIR R4 (or loopback demo HAPI FHIR R4) {@code Appointment}, {@code Practitioner},
 * {@code PractitionerRole}, {@code Location}, and conditional {@code ServiceRequest} reads.
 * Contains zero display copy, date formatting, or URL generation.
 *
 * @param status derived scheduling status (never {@code Condition} or diagnosis text)
 * @param nextSurgeryAt start instant of the earliest matched upcoming spine surgery, or
 *     {@code null} when no spine surgery is scheduled
 * @param spineVisits chronological upcoming matched Spine Visits (empty if none)
 * @param activeReferral newest active matching spine referral when {@code spineVisits} is empty,
 *     or {@code null}
 */
public record OutpatientSchedule(
        OutpatientStatus status,
        @Nullable Instant nextSurgeryAt,
        List<SpineVisit> spineVisits,
        @Nullable SpineReferral activeReferral) {

    /**
     * Defensive copy constructor ensuring {@code spineVisits} is immutable.
     */
    public OutpatientSchedule {
        spineVisits = List.copyOf(spineVisits);
    }
}
