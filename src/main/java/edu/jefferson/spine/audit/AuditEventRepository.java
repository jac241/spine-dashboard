package edu.jefferson.spine.audit;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data JPA repository for the append-only {@code audit_events} PostgreSQL table.
 *
 * <p><strong>Data Provenance:</strong> Reads and inserts local PostgreSQL audit records.
 */
public interface AuditEventRepository extends JpaRepository<AuditEventEntity, UUID> {

    /**
     * Lists audit events targeting a patient chart, newest first.
     *
     * @param patientId local {@code patients.id} surrogate UUID
     * @return chronological list ordered by {@code occurred_at DESC}
     */
    List<AuditEventEntity> findByPatientIdOrderByOccurredAtDesc(UUID patientId);

    /**
     * Lists audit events of a given type, newest first.
     *
     * @param eventType event type filter
     * @return chronological list ordered by {@code occurred_at DESC}
     */
    List<AuditEventEntity> findByEventTypeOrderByOccurredAtDesc(AuditEventType eventType);
}
