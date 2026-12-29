package edu.jefferson.spine.painmanagement;

import org.jspecify.annotations.Nullable;

/**
 * Pure domain summary of a patient's upcoming Pain Management visit status for the patient home
 * card.
 *
 * <p><strong>Data Provenance:</strong> Derived transiently by {@link PainVisitService} from live
 * Epic FHIR R4 (or loopback demo HAPI FHIR R4) reads via {@code FhirAppointmentLoader}:
 * {@code GET /Appointment?patient={id}&service-category=appointment&status=booked,arrived,checked-in&date=ge{today}},
 * deduplicated {@code GET /Practitioner/{id}}, {@code GET /PractitionerRole?practitioner={id}},
 * and {@code GET /Location/{id}} enrichment reads, plus conditional
 * {@code GET /ServiceRequest?patient={id}&status=active} when zero matched upcoming visits remain.
 * Contains visits and referral data only — zero placeholder procedure or medication counts, and zero
 * PostgreSQL persistence.
 *
 * @param status derived {@link PainVisitStatus}
 * @param upcomingCount total number of matched upcoming Pain Management visits
 * @param nextVisit earliest upcoming matched Pain Management visit, or {@code null} when none exist
 * @param activeReferral newest matching active referral when {@code upcomingCount == 0}, or
 *     {@code null} otherwise
 */
public record PainVisitsSummary(
        PainVisitStatus status,
        int upcomingCount,
        @Nullable PainVisit nextVisit,
        @Nullable PainReferral activeReferral) {}
