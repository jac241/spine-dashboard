package edu.jefferson.spine.physicaltherapy;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data JPA repository for relief-only ratings linked to read-only Epic FHIR Physical Therapy
 * appointments.
 *
 * <p><strong>Data Provenance:</strong> Reads and writes local PostgreSQL table
 * {@code physical_therapy_epic_session_ratings}. Every lookup is scoped strictly by {@code patientId} resolved
 * from the server-side authenticated principal.
 */
public interface PhysicalTherapyEpicSessionRatingRepository
        extends JpaRepository<PhysicalTherapyEpicSessionRatingEntity, UUID> {

    /**
     * Returns all Epic PT appointment relief ratings saved by {@code patientId}.
     *
     * <p><strong>Preconditions:</strong> {@code patientId} must come from server-side session
     * state.
     *
     * @param patientId owning local {@code patients.id} surrogate UUID
     * @return list of saved Epic rating entities (possibly empty)
     */
    List<PhysicalTherapyEpicSessionRatingEntity> findByPatientId(UUID patientId);

    /**
     * Looks up a patient's saved relief rating for a specific Epic FHIR {@code Appointment.id}.
     *
     * <p><strong>Preconditions:</strong> {@code patientId} must come from server-side session
     * state.
     *
     * @param patientId owning local {@code patients.id} surrogate UUID
     * @param fhirAppointmentId Epic FHIR {@code Appointment.id}
     * @return saved rating entity, or {@link Optional#empty()} when unrated
     */
    Optional<PhysicalTherapyEpicSessionRatingEntity> findByPatientIdAndFhirAppointmentId(
            UUID patientId, String fhirAppointmentId);

    /**
     * Looks up and pessimistically locks ({@code SELECT ... FOR UPDATE}) a patient's saved relief
     * rating for a specific Epic FHIR {@code Appointment.id}.
     *
     * <p><strong>Preconditions:</strong> Must execute inside an active database transaction.
     * {@code patientId} must come from server-side session state.
     *
     * @param patientId owning local {@code patients.id} surrogate UUID
     * @param fhirAppointmentId Epic FHIR {@code Appointment.id}
     * @return locked rating entity, or {@link Optional#empty()} when unrated
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT r FROM PhysicalTherapyEpicSessionRatingEntity r
            WHERE r.patientId = :patientId AND r.fhirAppointmentId = :fhirAppointmentId
            """)
    Optional<PhysicalTherapyEpicSessionRatingEntity> findLockedByPatientIdAndFhirAppointmentId(
            @Param("patientId") UUID patientId, @Param("fhirAppointmentId") String fhirAppointmentId);
}
