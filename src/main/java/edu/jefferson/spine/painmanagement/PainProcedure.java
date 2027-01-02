package edu.jefferson.spine.painmanagement;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Pure domain record representing a single completed spine pain procedure from either read-only
 * Epic FHIR R4 or local patient-entered PostgreSQL storage.
 *
 * <p><strong>Data Provenance:</strong> When {@code source == PainProcedureSource#EPIC}, sourced
 * live from Epic FHIR R4 ({@code GET /Procedure?patient={id}}, plus optional deduplicated
 * {@code GET /Practitioner/{id}} and {@code GET /Location/{id}} enrichment reads when FHIR
 * references exist without display text) or from the loopback demo HAPI FHIR R4 server when
 * {@code spine.demo.enabled=true}, with all manual relief/duration fields {@code null}. When
 * {@code source == PainProcedureSource#MANUAL}, sourced exclusively from local PostgreSQL table
 * {@code pain_management_manual_procedures}.
 *
 * @param source provenance source ({@link PainProcedureSource#EPIC} or
 *     {@link PainProcedureSource#MANUAL})
 * @param manualProcedureId local {@code pain_management_manual_procedures.id} UUID for manual
 *     entries, or {@code null} for Epic entries
 * @param fhirProcedureId FHIR {@code Procedure.id} for Epic entries, or {@code null} for manual
 *     entries
 * @param title procedure display title ({@code Procedure.code} for Epic or {@link PainProcedureType#displayLabel()}
 *     for manual entries)
 * @param procedureType closed {@link PainProcedureType} for manual entries, or {@code null} for
 *     Epic entries
 * @param spinalLevel optional normalized spinal level(s) for manual entries, or {@code null}
 * @param laterality optional {@link SpinalLaterality} for manual entries, or {@code null}
 * @param performedDate clinic-local performed calendar date (derived from {@code performedAt} for
 *     Epic entries when present; stored directly for manual entries), or {@code null} when absent
 *     on an Epic record
 * @param performedAt raw FHIR timestamp ({@code Procedure.performedDateTime} /
 *     {@code Procedure.performedPeriod.start}) for Epic entries, or {@code null} when absent or
 *     for manual entries
 * @param performerName resolved performer/clinician display name, or {@code null} when absent
 * @param locationName resolved clinic or facility name, or {@code null} when absent
 * @param bodySite comma-joined non-blank {@code Procedure.bodySite} labels for Epic entries, or
 *     {@code null}
 * @param reliefLevel patient-reported {@link PainReliefLevel} for manual entries, or {@code null}
 *     for Epic entries
 * @param reliefStillActive whether positive relief is still active today for manual entries, or
 *     {@code null} for Epic entries
 * @param reliefDurationValue positive duration count when manual relief wore off, or {@code null}
 * @param reliefDurationUnit unit paired with {@code reliefDurationValue}, or {@code null}
 */
public record PainProcedure(
        PainProcedureSource source,
        @Nullable UUID manualProcedureId,
        @Nullable String fhirProcedureId,
        String title,
        @Nullable PainProcedureType procedureType,
        @Nullable String spinalLevel,
        @Nullable SpinalLaterality laterality,
        @Nullable LocalDate performedDate,
        @Nullable Instant performedAt,
        @Nullable String performerName,
        @Nullable String locationName,
        @Nullable String bodySite,
        @Nullable PainReliefLevel reliefLevel,
        @Nullable Boolean reliefStillActive,
        @Nullable Integer reliefDurationValue,
        @Nullable PainReliefDurationUnit reliefDurationUnit) {}
