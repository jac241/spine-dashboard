package edu.jefferson.spine.painmanagement;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * Local patient-entered outside Pain Management visit record stored exclusively in PostgreSQL.
 *
 * <p><strong>Data Provenance:</strong> Stored locally in PostgreSQL table
 * {@code pain_management_manual_visits} (app-owned system of record). Never synchronized to or read
 * from Epic FHIR R4. Intentionally omits a stored {@code visit_timing} column; upcoming versus past
 * classification is derived at read and audit time from {@code visit_date} and optional
 * {@code visit_time} in the configured clinic timezone. Row-level metadata ({@code created_at},
 * {@code updated_at}, {@code created_by}, {@code updated_by}) is populated automatically via
 * {@link AuditingEntityListener}.
 */
@Entity
@Table(name = "pain_management_manual_visits")
@EntityListeners(AuditingEntityListener.class)
public class PainManagementManualVisitEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(name = "visit_date", nullable = false)
    private LocalDate visitDate;

    @Column(name = "visit_time")
    private @Nullable LocalTime visitTime;

    @Column(name = "clinic_name", nullable = false, length = 255)
    private String clinicName;

    @Column(name = "specialist_name", length = 255)
    private @Nullable String specialistName;

    @Column(name = "notes", length = 500)
    private @Nullable String notes;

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
    protected PainManagementManualVisitEntity() {}

    /**
     * Creates a new manual outside Pain Management visit entity with a freshly generated UUID
     * primary key.
     *
     * <p><strong>Preconditions:</strong> {@code patientId} must match the server-side
     * authenticated principal's {@code patients.id}. {@code clinicName}, {@code specialistName},
     * and {@code notes} should already be trimmed and length-validated against
     * {@link PainManagementManualVisitInput} constants.
     *
     * @param patientId owning local {@code patients.id} surrogate UUID
     * @param visitDate clinic-local visit date
     * @param visitTime optional clinic-local visit time, or {@code null}
     * @param clinicName non-blank trimmed clinic name ({@code <= 255} chars)
     * @param specialistName optional trimmed specialist name ({@code <= 255} chars), or
     *     {@code null}
     * @param notes optional trimmed visit focus or notes ({@code <= 500} chars), or {@code null}
     */
    public PainManagementManualVisitEntity(
            UUID patientId,
            LocalDate visitDate,
            @Nullable LocalTime visitTime,
            String clinicName,
            @Nullable String specialistName,
            @Nullable String notes) {
        this.id = UUID.randomUUID();
        this.patientId = patientId;
        this.visitDate = visitDate;
        this.visitTime = visitTime;
        this.clinicName = clinicName;
        this.specialistName = specialistName;
        this.notes = notes;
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

    public @Nullable LocalTime getVisitTime() {
        return visitTime;
    }

    public String getClinicName() {
        return clinicName;
    }

    public @Nullable String getSpecialistName() {
        return specialistName;
    }

    public @Nullable String getNotes() {
        return notes;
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
     * Updates all editable fields of this manual outside Pain Management visit.
     *
     * <p><strong>Preconditions:</strong> Caller must verify ownership by {@code patientId} and
     * validate bounds before invoking.
     *
     * @param input validated manual visit update values
     */
    public void update(PainManagementManualVisitInput input) {
        this.visitDate = input.visitDate();
        this.visitTime = input.visitTime();
        this.clinicName = input.clinicName();
        this.specialistName = input.specialistName();
        this.notes = input.notes();
    }
}
