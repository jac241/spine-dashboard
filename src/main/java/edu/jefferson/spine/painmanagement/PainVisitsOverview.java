package edu.jefferson.spine.painmanagement;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain overview of a patient's upcoming Pain Management visits and conditional active
 * referral.
 *
 * <p><strong>Data Provenance:</strong> Assembled transiently by {@link PainVisitService} from live
 * Epic FHIR R4 (or loopback demo HAPI FHIR R4) reads via {@code FhirAppointmentLoader}:
 * {@code GET /Appointment?patient={id}&service-category=appointment&status=booked,arrived,checked-in&date=ge{today}},
 * deduplicated {@code GET /Practitioner/{id}}, {@code GET /PractitionerRole?practitioner={id}},
 * and {@code GET /Location/{id}} enrichment reads, plus conditional
 * {@code GET /ServiceRequest?patient={id}&status=active} when zero matched upcoming visits remain.
 * Performs zero local PostgreSQL reads or writes.
 *
 * @param status derived {@link PainVisitStatus}
 * @param upcomingVisits immutable list of upcoming matched Pain Management visits ordered
 *     chronologically ascending
 * @param activeReferral newest matching active referral when {@code upcomingVisits} is empty, or
 *     {@code null} otherwise
 */
public record PainVisitsOverview(
        PainVisitStatus status,
        List<PainVisit> upcomingVisits,
        @Nullable PainReferral activeReferral) {

    public PainVisitsOverview {
        upcomingVisits = List.copyOf(upcomingVisits);
    }
}
