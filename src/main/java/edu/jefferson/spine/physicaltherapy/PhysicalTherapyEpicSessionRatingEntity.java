package edu.jefferson.spine.physicaltherapy;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * Local patient-reported symptom relief rating attached to a read-only Epic FHIR R4 Physical
 * Therapy {@code Appointment}.
 *
 * <p><strong>Data Provenance:</strong> Stored locally in PostgreSQL table
 * {@code physical_therapy_epic_session_ratings} keyed uniquely by {@code (patient_id, fhir_appointment_id)}.
 * Duplicates zero Epic clinic, therapist, or visit-date PHI. Row-level audit metadata is populated
 * automatically via {@link AuditingEntityListener}.
 */
@Entity
@Table(
        name = "physical_therapy_epic_session_ratings",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uq_physical_therapy_epic_session_ratings_patient_appt",
                        columnNames = {"patient_id", "fhir_appointment_id"}))
@EntityListeners(AuditingEntityListener.class)
public class PhysicalTherapyEpicSessionRatingEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(name = "fhir_appointment_id", nullable = false, updatable = false, length = 128)
    private String fhirAppointmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "relief_outcome", nullable = false, length = 16)
    private PhysicalTherapyReliefOutcome reliefOutcome;

    @Column(name = "relief_percent", nullable = false)
    private short reliefPercent;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private @Nullable Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private @Nullable Instant updatedAt;

    @CreatedBy
    @Column(name = "created_by", nullable = false, updatable = false, length = 255)
    private @Nullable String createdBy;

    @LastModifiedBy
    @Column(name = "updated_by", nullable = false, length = 255)
    private @Nullable String updatedBy;

    /** Required by JPA; application code should use the parameterized constructor. */
    @SuppressWarnings("NullAway.Init")
    protected PhysicalTherapyEpicSessionRatingEntity() {}

    /**
     * Creates a new relief rating row linking a patient to an Epic FHIR PT {@code Appointment.id}.
     *
     * <p><strong>Preconditions:</strong> Caller must verify via live FHIR R4 that
     * {@code fhirAppointmentId} belongs to the authenticated patient's matched {@code fulfilled} PT
     * appointments within the lookback window before inserting.
     *
     * @param patientId owning local {@code patients.id} surrogate UUID
     * @param fhirAppointmentId validated FHIR {@code Appointment.id}
     * @param reliefRating validated relief rating pair
     */
    public PhysicalTherapyEpicSessionRatingEntity(
            UUID patientId, String fhirAppointmentId, PhysicalTherapyReliefRating reliefRating) {
        this.id = UUID.randomUUID();
        this.patientId = patientId;
        this.fhirAppointmentId = fhirAppointmentId;
        this.reliefOutcome = reliefRating.outcome();
        this.reliefPercent = (short) reliefRating.percent();
    }

    public UUID getId() {
        return id;
    }

    public UUID getPatientId() {
        return patientId;
    }

    public String getFhirAppointmentId() {
        return fhirAppointmentId;
    }

    public PhysicalTherapyReliefOutcome getReliefOutcome() {
        return reliefOutcome;
    }

    public short getReliefPercent() {
        return reliefPercent;
    }

    public @Nullable Instant getCreatedAt() {
        return createdAt;
    }

    public @Nullable Instant getUpdatedAt() {
        return updatedAt;
    }

    public @Nullable String getCreatedBy() {
        return createdBy;
    }

    public @Nullable String getUpdatedBy() {
        return updatedBy;
    }

    /**
     * Converts stored relief columns into a validated {@link PhysicalTherapyReliefRating}.
     *
     * @return immutable {@link PhysicalTherapyReliefRating}
     */
    public PhysicalTherapyReliefRating toReliefRating() {
        return PhysicalTherapyReliefRating.of(reliefOutcome, reliefPercent);
    }

    /**
     * Updates the stored symptom relief rating pair for this Epic appointment.
     *
     * @param reliefRating validated relief rating pair
     */
    public void updateRelief(PhysicalTherapyReliefRating reliefRating) {
        this.reliefOutcome = reliefRating.outcome();
        this.reliefPercent = (short) reliefRating.percent();
    }
}
