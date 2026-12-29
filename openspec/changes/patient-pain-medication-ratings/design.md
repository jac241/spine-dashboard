# Design

## Context

Depends on `patient-pain-manual-medications` (Change 7). Completes the 8-change Pain Management roadmap (plus Change 0 prerequisite refactor). Matches the separation-of-provenance pattern of `physical_therapy_epic_session_ratings` and `pain_management_epic_procedure_ratings`.

## Goals / Non-Goals

**Goals:**
- Let patients rate effectiveness and capture side-effect notes on both Epic-synced and manual pain medications.
- Prevent accidental writes by replacing the Stitch mockup's single-click cycling pill with explicit `Save` + `Cancel` controls.
- Preserve strict ownership isolation, non-PHI auditing, and clinical safety invariants (zero hold computation).

**Non-Goals:**
- Writing back to Epic `MedicationRequest` resources.
- Auto-computing anticoagulant holds or changing Epic medication status.

## Proposed Database Schema (`V9__create_pain_management_epic_medication_ratings.sql`)

```sql
CREATE TABLE pain_management_epic_medication_ratings (
    id                         UUID PRIMARY KEY,
    patient_id                 UUID         NOT NULL REFERENCES patients (id),
    fhir_medication_request_id VARCHAR(128) NOT NULL,
    relief_level               VARCHAR(32)  NOT NULL,
    side_effects_notes         VARCHAR(500),
    created_at                 TIMESTAMPTZ  NOT NULL,
    updated_at                 TIMESTAMPTZ  NOT NULL,
    created_by                 VARCHAR(255) NOT NULL,
    updated_by                 VARCHAR(255) NOT NULL,
    CONSTRAINT uq_pain_management_epic_med_ratings_patient_med
        UNIQUE (patient_id, fhir_medication_request_id)
);

CREATE INDEX idx_pain_management_epic_medication_ratings_patient
    ON pain_management_epic_medication_ratings (patient_id);
```

**Justification:**
- Stores strictly patient-owned relief rating and notes alongside read-only Epic `MedicationRequest` IDs (zero copied medication names, doses, or prescribers).
- Unique constraint enables idempotent upsert per `(patient_id, fhir_medication_request_id)` while keeping distinct patients isolated.
- Index supports fast batch overlay reads per patient.

## Decisions

### 1. Ownership Verification & Single-Card HTMX Swap
- `PUT /patient/pain-management/epic-medications/{fhirMedicationRequestId}/rating` confirms `{fhirMedicationRequestId}` exists in the authenticated patient's matched Epic pain medications before upserting (returning `404` otherwise).
- Returns only the updated `#pain-medication-card-*` via `outerHTML` plus `@template.components.toastOob`.

### 2. Explicit Save Pattern
- Clicking one of the 4 relief options (`Significant`, `Partial Relief`, `Minimal`, `No Relief`) or editing optional notes reveals/enables `Save` (with `buttonSpinner` + `hx-disabled-elt`) and neutral `Cancel` without auto-saving on click.

## Risks / Trade-offs

- **Constraint naming length:** PostgreSQL caps identifiers at 63 characters; verify `uq_pain_management_epic_med_ratings_patient_med` (45 chars) and `idx_pain_management_epic_medication_ratings_patient` (51 chars) both sit safely below 63 characters.
- **Patients wanting to flag `"Stopped — side effects"` on an Epic-listed `active` med:** Captured in Open Decisions below; adding a nullable `patient_reported_status` column is trivial before `V9` is finalized.

## Open Decisions to Refine Before Apply

1. **Schema Approval Gate (Mandatory):** Review and approve `V9__create_pain_management_epic_medication_ratings.sql` DDL above before creating the migration file.
2. **Explicit `Save` vs. Immediate Toggle (Default: explicit `Save` + `Cancel`):** Confirm keeping explicit `Save` (matching PT and Procedure ratings) over single-click auto-save.
3. **Optional Patient-Reported Status on Epic Meds (Default: omit in `V9`):** Confirm whether patients should also flag a local note like `Stopped — side effects` on an Epic `MedicationRequest` without mutating Epic.
