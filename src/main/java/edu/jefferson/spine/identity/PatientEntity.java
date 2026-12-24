package edu.jefferson.spine.identity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

/**
 * Local patient identity entity linking app-owned clinical workflows to Epic FHIR and MRN
 * identifiers.
 *
 * <p><strong>Data Provenance:</strong> Stored locally in PostgreSQL table {@code patients}.
 * {@code id}, {@code lastLoginAt}, and audit metadata columns are owned locally.
 * {@code fhirPatientId}, {@code mrnSystem}, {@code mrnValue}, and {@code displayName} are sourced
 * from Epic FHIR R4 ({@code GET /Patient/{id}}) and cached/refreshed locally.
 */
@Entity
@Table(name = "patients")
@EntityListeners(AuditingEntityListener.class)
public class PatientEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "fhir_patient_id", unique = true, length = 128)
    private @Nullable String fhirPatientId;

    @Column(name = "mrn_system", length = 255)
    private @Nullable String mrnSystem;

    @Column(name = "mrn_value", length = 64)
    private @Nullable String mrnValue;

    @Column(name = "display_name", length = 255)
    private @Nullable String displayName;

    @Column(name = "last_login_at")
    private @Nullable Instant lastLoginAt;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private @Nullable Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    private @Nullable Instant updatedAt;

    @CreatedBy
    @Column(name = "created_by", nullable = false, updatable = false)
    private @Nullable String createdBy;

    @LastModifiedBy
    @Column(name = "updated_by", nullable = false)
    private @Nullable String updatedBy;

    /** Required by JPA; application code should use the parameterized constructor. */
    @SuppressWarnings("NullAway.Init")
    protected PatientEntity() {}

    /**
     * Creates a new patient identity row with a freshly generated surrogate UUID.
     *
     * <p><strong>Preconditions:</strong> If {@code mrnSystem} or {@code mrnValue} is supplied, both
     * should come from an Epic FHIR {@code Patient.identifier} entry coded {@code MR}.
     *
     * @param fhirPatientId Epic FHIR {@code Patient.id}, or {@code null} if pre-created by MRN only
     * @param mrnSystem MRN OID system URI, or {@code null} if absent in sandbox
     * @param mrnValue MRN string value, or {@code null} if absent in sandbox
     * @param displayName patient display name cached from FHIR
     */
    public PatientEntity(
            @Nullable String fhirPatientId,
            @Nullable String mrnSystem,
            @Nullable String mrnValue,
            @Nullable String displayName) {
        this.id = UUID.randomUUID();
        this.fhirPatientId = fhirPatientId;
        this.mrnSystem = mrnSystem;
        this.mrnValue = mrnValue;
        this.displayName = displayName;
    }

    public UUID getId() {
        return id;
    }

    public @Nullable String getFhirPatientId() {
        return fhirPatientId;
    }

    public @Nullable String getMrnSystem() {
        return mrnSystem;
    }

    public @Nullable String getMrnValue() {
        return mrnValue;
    }

    public @Nullable String getDisplayName() {
        return displayName;
    }

    public @Nullable Instant getLastLoginAt() {
        return lastLoginAt;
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
     * Updates {@code last_login_at} to the given timestamp.
     *
     * @param when UTC instant when authentication succeeded
     */
    public void recordLogin(Instant when) {
        this.lastLoginAt = when;
    }

    /**
     * Attaches an Epic FHIR {@code Patient.id} and refreshes cached {@code displayName} when
     * non-blank.
     *
     * @param fhirPatientId Epic FHIR {@code Patient.id}
     * @param refreshedDisplayName latest display name from FHIR, or {@code null} to keep existing
     */
    public void linkFhirProfile(String fhirPatientId, @Nullable String refreshedDisplayName) {
        this.fhirPatientId = fhirPatientId;
        refreshDisplayName(refreshedDisplayName);
    }

    /**
     * Refreshes the locally cached display name when a non-blank FHIR value is provided.
     *
     * @param refreshedDisplayName latest display name from Epic FHIR {@code Patient}
     */
    public void refreshDisplayName(@Nullable String refreshedDisplayName) {
        if (refreshedDisplayName != null && !refreshedDisplayName.isBlank()) {
            this.displayName = refreshedDisplayName;
        }
    }
}
