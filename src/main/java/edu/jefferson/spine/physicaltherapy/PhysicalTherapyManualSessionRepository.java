package edu.jefferson.spine.physicaltherapy;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data JPA repository for locally persisted manual Physical Therapy sessions.
 *
 * <p><strong>Data Provenance:</strong> Reads and writes local PostgreSQL table
 * {@code physical_therapy_manual_sessions}. Every lookup is scoped strictly by {@code patientId} resolved from
 * the server-side authenticated principal to enforce patient isolation.
 */
public interface PhysicalTherapyManualSessionRepository
        extends JpaRepository<PhysicalTherapyManualSessionEntity, UUID> {

    /**
     * Lists a patient's manual PT sessions on or after {@code fromDate}, ordered newest-first by
     * visit date and creation timestamp.
     *
     * <p><strong>Preconditions:</strong> {@code patientId} must come from server-side session
     * state; {@code fromDate} should match the clinic-timezone lookback boundary used for Epic
     * {@code Appointment} queries.
     *
     * @param patientId owning local {@code patients.id} surrogate UUID
     * @param fromDate inclusive lower bound visit date
     * @return matching manual session entities ordered reverse-chronologically
     */
    List<PhysicalTherapyManualSessionEntity>
            findByPatientIdAndVisitDateGreaterThanEqualOrderByVisitDateDescCreatedAtDesc(
                    UUID patientId, LocalDate fromDate);

    /**
     * Looks up a single manual PT session strictly scoped to {@code patientId}.
     *
     * <p><strong>Preconditions:</strong> {@code patientId} must come from server-side session
     * state so cross-patient session IDs return {@link Optional#empty()}.
     *
     * @param id manual session UUID
     * @param patientId owning local {@code patients.id} surrogate UUID
     * @return matching entity, or {@link Optional#empty()} if absent or owned by another patient
     */
    Optional<PhysicalTherapyManualSessionEntity> findByIdAndPatientId(UUID id, UUID patientId);
}
