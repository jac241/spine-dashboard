# Design

## Context

Depends on `patient-pain-medications-readonly` (Change 3). Two Stitch form mockups were downloaded during exploration:
- **Option A** ([AddMedAutocompleteCard.html](file:///home/jac241/git/jac241/spine-dashboard/html/AddMedAutocompleteCard.html)): curated spine med autocomplete (`Rx`/`OTC`), quick-tap dose chips + `Custom`, binary status (`Currently Taking` / `Tried in Past`), 4-option relief grid, optional side effects/notes.
- **Option B** ([AddMedStructuredCard.html](file:///home/jac241/git/jac241/spine-dashboard/html/AddMedStructuredCard.html)): free-text bottle entry (name, strength/dose, frequency select), richer 4-option status (`Currently taking`, `Stopped — side effects`, `Stopped — did not help`, `Finished short course`), 4-option relief grid, optional side effects/notes.

## Goals / Non-Goals

**Goals:**
- Persist patient-entered pain medications locally with full edit/delete and audit trails.
- Preserve schema compatibility across Option A, Option B, or a Hybrid UI by making `frequency` nullable and keeping `medication_status` as an un-CHECKed `VARCHAR(32)`.
- Uphold clinical safety (never compute pre-op holds from logged medications).

**Non-Goals:**
- Rating overlays on read-only Epic `MedicationRequest` records (Change 8).
- External drug-database API lookups (curated list lives locally in config/template).

## Proposed Database Schema (`V8__create_pain_management_manual_medications.sql`)

```sql
CREATE TABLE pain_management_manual_medications (
    id                 UUID PRIMARY KEY,
    patient_id         UUID         NOT NULL REFERENCES patients (id),
    medication_name    VARCHAR(255) NOT NULL,
    dose               VARCHAR(128),
    frequency          VARCHAR(64),
    medication_status  VARCHAR(32)  NOT NULL,
    relief_level       VARCHAR(32)  NOT NULL,
    side_effects_notes VARCHAR(500),
    created_at         TIMESTAMPTZ  NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL,
    created_by         VARCHAR(255) NOT NULL,
    updated_by         VARCHAR(255) NOT NULL
);

CREATE INDEX idx_pain_management_manual_medications_patient_created
    ON pain_management_manual_medications (patient_id, created_at DESC);
```

**Justification:**
- Surrogate `UUID id` + `patient_id` FK align with existing tables.
- Nullable `dose` and `frequency` support both Option A (dose chips, no frequency) and Option B / Hybrid (strength + frequency select).
- `medication_status` omits a rigid DB `CHECK` constraint so choosing Option A's 2-value status vs. Option B's 4-value status requires zero migration churn.

## Decisions

### 1. Default Form UX: Option A Quick-Pick (Refinable Before Apply)
- Default proposal adopts Option A's quick-pick autocomplete + dose chips + `Custom` input + 4-level relief + optional side effects/notes, implemented entirely in external `/js/pain-management.js` under strict CSP.
- Pairs `Save` with neutral `Cancel`, `hx-disabled-elt`, `buttonSpinner`, and `@template.components.toastOob`.

### 2. Clinical Safety & Non-PHI Auditing
- Display strictly as patient-reported history; never render anticoagulant/medication hold guidance.
- Strip `medicationName`, `dose`, and `sideEffectsNotes` from `audit_events.details`.

## Risks / Trade-offs

- **Option A omits frequency and discontinuation reason:** Captured as the primary refinement decision below; database schema already accommodates Option B and Hybrid without altering `V8`.

## Open Decisions to Refine Before Apply

1. **Schema Approval Gate (Mandatory):** Review and approve `V8__create_pain_management_manual_medications.sql` DDL above before creating the migration file.
2. **Form Design — Option A vs. Option B vs. Hybrid (Default: Option A Quick-Pick):** Confirm whether to ship **Option A** (quick-pick autocomplete + dose chips + 2-state status), **Option B** (guided bottle entry + frequency + 4-state status), or a **Hybrid** (Option A quick-pick autocomplete/dose chips + Option B's richer 4-state status `Currently taking` / `Stopped — side effects` / `Stopped — did not help` / `Finished short course` and optional frequency select).
3. **Curated Medication Suggestions List:** Confirm exact default Rx/OTC suggestions and dose chips (e.g., Gabapentin, Pregabalin, Duloxetine, Ibuprofen, Naproxen, Meloxicam, Cyclobenzaprine, Acetaminophen).
