package edu.jefferson.spine.web.presenter;

import edu.jefferson.spine.painmanagement.PainProcedureSource;
import edu.jefferson.spine.painmanagement.PainReliefLevel;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Immutable view model for a single spine pain procedure card rendered inside
 * {@code #pain-procedures} on {@code /patient/pain-management}.
 *
 * <p><strong>Data Provenance:</strong> Built per request by {@link PainManagementPresenter} from
 * pure domain {@code PainProcedure} records returned by {@code PainProcedureService} — either
 * read-only live Epic FHIR R4 (or loopback demo HAPI FHIR R4 {@code GET /Procedure?patient={id}},
 * plus optional enrichment) with zero relief/duration/edit/delete fields, or locally persisted
 * PostgreSQL rows from {@code pain_management_manual_procedures}.
 *
 * @param source provenance source ({@link PainProcedureSource#EPIC} or
 *     {@link PainProcedureSource#MANUAL})
 * @param domId unique DOM element ID for single-card HTMX edit swaps
 * @param fhirProcedureId FHIR {@code Procedure.id} for Epic entries, or {@code null}
 * @param manualProcedureId local {@code pain_management_manual_procedures.id} for manual entries,
 *     or {@code null}
 * @param title procedure display title
 * @param performedDateFormatted performed calendar date formatted in the configured clinic timezone
 *     (for example, {@code Nov 15, 2026}), or {@code null} when absent on an Epic record
 * @param performerName resolved performer/clinician display name, or {@code null} when absent
 * @param locationName resolved clinic or facility name, or {@code null} when absent
 * @param bodySite comma-joined Epic {@code bodySite} labels, or {@code null}
 * @param anatomySummary manual {@code spinalLevel} and {@code laterality} joined with
 *     {@code " · "}, or {@code null} when neither is provided or for Epic entries
 * @param reliefLevel manual {@link PainReliefLevel}, or {@code null} for Epic entries
 * @param reliefLabel display label for {@code reliefLevel}, or {@code null} for Epic entries
 * @param reliefDurationLabel formatted duration summary for manual positive relief ({@code "Still
 *     active"}, {@code "Wore off after N Unit(s)"}, or {@code "Duration not sure"}), or
 *     {@code null} for Epic entries or {@code NO_RELIEF}
 * @param editUrl inline edit endpoint for manual entries, or {@code null} for Epic entries
 * @param deleteUrl delete endpoint for manual entries, or {@code null} for Epic entries
 */
public record PainProcedureCardView(
        PainProcedureSource source,
        String domId,
        @Nullable String fhirProcedureId,
        @Nullable UUID manualProcedureId,
        String title,
        @Nullable String performedDateFormatted,
        @Nullable String performerName,
        @Nullable String locationName,
        @Nullable String bodySite,
        @Nullable String anatomySummary,
        @Nullable PainReliefLevel reliefLevel,
        @Nullable String reliefLabel,
        @Nullable String reliefDurationLabel,
        @Nullable String editUrl,
        @Nullable String deleteUrl) {

    public boolean manualSource() {
        return source == PainProcedureSource.MANUAL;
    }
}
