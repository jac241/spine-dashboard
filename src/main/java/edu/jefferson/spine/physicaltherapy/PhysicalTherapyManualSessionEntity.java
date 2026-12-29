package edu.jefferson.spine.physicaltherapy;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * Local patient-entered Physical Therapy session record stored exclusively in PostgreSQL.
 *
 * <p><strong>Data Provenance:</strong> Stored locally in PostgreSQL table
 * {@code physical_therapy_manual_sessions} (app-owned system of record). Never synchronized to or read from Epic
 * FHIR R4. Row-level metadata ({@code created_at}, {@code updated_at}, {@code created_by},
 * {@code updated_by}) is populated automatically via {@link AuditingEntityListener}.
 */
@Entity
@Table(name = "physical_therapy_manual_sessions")
@EntityListeners(AuditingEntityListener.class)
public class PhysicalTherapyManualSessionEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(name = "visit_date", nullable = false)
    private LocalDate visitDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "modality", nullable = false, length = 64)
    private PhysicalTherapyModality modality;

    @Column(name = "clinic_name", nullable = false, length = 255)
    private String clinicName;

    @Column(name = "therapist_name", length = 255)
    private @Nullable String therapistName;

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
    protected PhysicalTherapyManualSessionEntity() {}

    /**
     * Creates a new manual PT session entity with a freshly generated UUID primary key.
     *
     * <p><strong>Preconditions:</strong> {@code patientId} must match the server-side
     * authenticated principal's {@code patients.id}. {@code clinicName} and {@code therapistName}
     * should already be trimmed and length-validated ({@code <= 255} chars), and
     * {@code reliefRating} must satisfy {@code chk_physical_therapy_manual_relief}.
     *
     * @param patientId owning local {@code patients.id} surrogate UUID
     * @param visitDate clinic-local visit date
     * @param modality selected {@link PhysicalTherapyModality}
     * @param clinicName non-blank trimmed clinic name
     * @param therapistName optional trimmed therapist name, or {@code null}
     * @param reliefRating validated relief rating pair
     */
    public PhysicalTherapyManualSessionEntity(
            UUID patientId,
            LocalDate visitDate,
            PhysicalTherapyModality modality,
            String clinicName,
            @Nullable String therapistName,
            PhysicalTherapyReliefRating reliefRating) {
        this.id = UUID.randomUUID();
        this.patientId = patientId;
        this.visitDate = visitDate;
        this.modality = modality;
        this.clinicName = clinicName;
        this.therapistName = therapistName;
        this.reliefOutcome = reliefRating.outcome();
        this.reliefPercent = (short) reliefRating.percent();
    }

    public UUID getId() {
        return id;
    }

    public UUID getPatientId() {
        return patientId;
    }

    public LocalDate getVisitDate() {
        return visitDate;
    }

    public PhysicalTherapyModality getModality() {
        return modality;
    }

    public String getClinicName() {
        return clinicName;
    }

    public @Nullable String getTherapistName() {
        return therapistName;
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
     * Updates all editable fields of this manual PT session.
     *
     * <p><strong>Preconditions:</strong> Caller must verify ownership by {@code patientId} and
     * validate bounds before invoking.
     *
     * @param input validated manual session update values
     */
    public void update(PhysicalTherapyManualSessionInput input) {
        this.visitDate = input.visitDate();
        this.modality = input.modality();
        this.clinicName = input.clinicName();
        this.therapistName = input.therapistName();
        updateRelief(input.reliefRating());
    }

    /**
     * Updates only the symptom relief rating columns.
     *
     * @param reliefRating validated relief rating pair
     */
    public void updateRelief(PhysicalTherapyReliefRating reliefRating) {
        this.reliefOutcome = reliefRating.outcome();
        this.reliefPercent = (short) reliefRating.percent();
    }
}
