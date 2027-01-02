package edu.jefferson.spine.painmanagement;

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
 * Local patient-entered outside spine pain procedure record stored exclusively in PostgreSQL.
 *
 * <p><strong>Data Provenance:</strong> Stored locally in PostgreSQL table
 * {@code pain_management_manual_procedures} (app-owned system of record). Never synchronized to or
 * read from Epic FHIR R4. Captures structured procedure type, optional spinal level and laterality,
 * exact relief duration ({@code relief_still_active}, {@code relief_duration_value},
 * {@code relief_duration_unit}), and optional clinic/performer attribution. Row-level metadata
 * ({@code created_at}, {@code updated_at}, {@code created_by}, {@code updated_by}) is populated
 * automatically via {@link AuditingEntityListener}.
 */
@Entity
@Table(name = "pain_management_manual_procedures")
@EntityListeners(AuditingEntityListener.class)
public class PainManagementManualProcedureEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Enumerated(EnumType.STRING)
    @Column(name = "procedure_type", nullable = false, length = 64)
    private PainProcedureType procedureType;

    @Column(name = "spinal_level", length = 64)
    private @Nullable String spinalLevel;

    @Enumerated(EnumType.STRING)
    @Column(name = "laterality", length = 16)
    private @Nullable SpinalLaterality laterality;

    @Column(name = "procedure_date", nullable = false)
    private LocalDate procedureDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "relief_level", nullable = false, length = 32)
    private PainReliefLevel reliefLevel;

    @Column(name = "relief_still_active", nullable = false)
    private boolean reliefStillActive;

    @Column(name = "relief_duration_value")
    private @Nullable Short reliefDurationValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "relief_duration_unit", length = 16)
    private @Nullable PainReliefDurationUnit reliefDurationUnit;

    @Column(name = "clinic_name", length = 255)
    private @Nullable String clinicName;

    @Column(name = "performer_name", length = 255)
    private @Nullable String performerName;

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
    protected PainManagementManualProcedureEntity() {}

    /**
     * Creates a new manual outside spine pain procedure entity with a freshly generated UUID
     * primary key.
     *
     * <p><strong>Preconditions:</strong> {@code patientId} must match the server-side
     * authenticated principal's {@code patients.id}. {@code input} must already be normalized and
     * validated against {@link PainManagementManualProcedureInput} bounds and
     * {@code chk_pain_management_manual_procedure_duration}.
     *
     * @param patientId owning local {@code patients.id} surrogate UUID
     * @param input validated manual procedure fields
     */
    public PainManagementManualProcedureEntity(UUID patientId, PainManagementManualProcedureInput input) {
        this.id = UUID.randomUUID();
        this.patientId = patientId;
        this.procedureType = input.procedureType();
        this.spinalLevel = input.spinalLevel();
        this.laterality = input.laterality();
        this.procedureDate = input.procedureDate();
        this.reliefLevel = input.reliefLevel();
        this.reliefStillActive = input.reliefStillActive();
        Integer durationValue = input.reliefDurationValue();
        this.reliefDurationValue = durationValue != null ? durationValue.shortValue() : null;
        this.reliefDurationUnit = input.reliefDurationUnit();
        this.clinicName = input.clinicName();
        this.performerName = input.performerName();
    }

    public UUID getId() {
        return id;
    }

    public UUID getPatientId() {
        return patientId;
    }

    public PainProcedureType getProcedureType() {
        return procedureType;
    }

    public @Nullable String getSpinalLevel() {
        return spinalLevel;
    }

    public @Nullable SpinalLaterality getLaterality() {
        return laterality;
    }

    public LocalDate getProcedureDate() {
        return procedureDate;
    }

    public PainReliefLevel getReliefLevel() {
        return reliefLevel;
    }

    public boolean isReliefStillActive() {
        return reliefStillActive;
    }

    public @Nullable Integer getReliefDurationValue() {
        return reliefDurationValue != null ? reliefDurationValue.intValue() : null;
    }

    public @Nullable PainReliefDurationUnit getReliefDurationUnit() {
        return reliefDurationUnit;
    }

    public @Nullable String getClinicName() {
        return clinicName;
    }

    public @Nullable String getPerformerName() {
        return performerName;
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
     * Updates all editable fields of this manual outside spine pain procedure.
     *
     * <p><strong>Preconditions:</strong> Caller must hold an ownership-scoped
     * {@code PESSIMISTIC_WRITE} lock for {@code patientId} and validate all cross-field duration
     * and length invariants before invoking.
     *
     * @param input validated manual procedure replacement values
     */
    public void update(PainManagementManualProcedureInput input) {
        this.procedureType = input.procedureType();
        this.spinalLevel = input.spinalLevel();
        this.laterality = input.laterality();
        this.procedureDate = input.procedureDate();
        this.reliefLevel = input.reliefLevel();
        this.reliefStillActive = input.reliefStillActive();
        Integer durationValue = input.reliefDurationValue();
        this.reliefDurationValue = durationValue != null ? durationValue.shortValue() : null;
        this.reliefDurationUnit = input.reliefDurationUnit();
        this.clinicName = input.clinicName();
        this.performerName = input.performerName();
    }
}
