package edu.jefferson.spine.painmanagement;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data JPA repository for locally persisted outside Pain Management visits.
 *
 * <p><strong>Data Provenance:</strong> Reads and writes local PostgreSQL table
 * {@code pain_management_manual_visits}. Every lookup is scoped strictly by {@code patientId}
 * resolved from the server-side authenticated principal to enforce patient isolation.
 */
public interface PainManagementManualVisitRepository extends JpaRepository<PainManagementManualVisitEntity, UUID> {

    /**
     * Lists all manual outside Pain Management visits owned by {@code patientId}, ordered
     * reverse-chronologically by visit date and creation timestamp.
     *
     * <p><strong>Preconditions:</strong> {@code patientId} must come from server-side session
     * state.
     *
     * @param patientId owning local {@code patients.id} surrogate UUID
     * @return matching manual visit entities ordered by {@code visit_date DESC, created_at DESC}
     */
    List<PainManagementManualVisitEntity> findByPatientIdOrderByVisitDateDescCreatedAtDesc(UUID patientId);

    /**
     * Looks up a single manual outside Pain Management visit strictly scoped to
     * {@code patientId}.
     *
     * <p><strong>Preconditions:</strong> {@code patientId} must come from server-side session
     * state so cross-patient visit IDs return {@link Optional#empty()}.
     *
     * @param id manual visit UUID
     * @param patientId owning local {@code patients.id} surrogate UUID
     * @return matching entity, or {@link Optional#empty()} if absent or owned by another patient
     */
    Optional<PainManagementManualVisitEntity> findByIdAndPatientId(UUID id, UUID patientId);

    /**
     * Looks up and pessimistically locks ({@code SELECT ... FOR UPDATE}) a single manual outside
     * Pain Management visit strictly scoped to {@code patientId}.
     *
     * <p><strong>Preconditions:</strong> Must execute inside an active database transaction.
     * {@code patientId} must come from server-side session state.
     *
     * @param id manual visit UUID
     * @param patientId owning local {@code patients.id} surrogate UUID
     * @return locked matching entity, or {@link Optional#empty()} if absent or owned by another
     *     patient
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM PainManagementManualVisitEntity v WHERE v.id = :id AND v.patientId = :patientId")
    Optional<PainManagementManualVisitEntity> findLockedByIdAndPatientId(
            @Param("id") UUID id, @Param("patientId") UUID patientId);
}
