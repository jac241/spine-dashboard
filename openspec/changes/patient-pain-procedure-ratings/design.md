# Design

## Context

Depends on `patient-pain-manual-procedures` (Change 5). Mirrors `physical_therapy_epic_session_ratings` (`V3`/`V4`): read-only Epic FHIR resource metadata stays in Epic, while patient-reported outcomes live locally in PostgreSQL keyed by `(patient_id, fhir_procedure_id)`.

## Goals / Non-Goals

**Goals:**
- Capture `Still Active` / `Wore Off` / `No Relief`, optional relief level, duration, and patient notes on Epic procedures and `current_status` on manual procedures.
- Prevent accidental writes via explicit `Save` + `Cancel` controls on dirty cards.
- Enforce FHIR ownership verification and non-PHI auditing.

**Non-Goals:**
- Writing back to Epic `Procedure` resources.
- Medication ratings (Change 8).

## Proposed Database Schema (`V7__create_pain_management_epic_procedure_ratings.sql`)

```sql
CREATE TABLE pain_management_epic_procedure_ratings (
    id                UUID PRIMARY KEY,
    patient_id        UUID         NOT NULL REFERENCES patients (id),
    fhir_procedure_id VARCHAR(128) NOT NULL,
    relief_level      VARCHAR(32),
    relief_duration   VARCHAR(32),
    current_status    VARCHAR(32)  NOT NULL,
    patient_notes     VARCHAR(500),
    created_at        TIMESTAMPTZ  NOT NULL,
    updated_at        TIMESTAMPTZ  NOT NULL,
    created_by        VARCHAR(255) NOT NULL,
    updated_by        VARCHAR(255) NOT NULL,
    CONSTRAINT uq_pain_management_epic_procedure_ratings_patient_proc
        UNIQUE (patient_id, fhir_procedure_id),
    CONSTRAINT chk_pain_management_epic_procedure_status
        CHECK (current_status IN ('STILL_ACTIVE', 'WORE_OFF', 'NO_RELIEF'))
);

CREATE INDEX idx_pain_management_epic_procedure_ratings_patient
    ON pain_management_epic_procedure_ratings (patient_id);

ALTER TABLE pain_management_manual_procedures
    ADD COLUMN current_status VARCHAR(32);

ALTER TABLE pain_management_manual_procedures
    ADD CONSTRAINT chk_pain_management_manual_procedure_status
        CHECK (current_status IS NULL OR current_status IN ('STILL_ACTIVE', 'WORE_OFF', 'NO_RELIEF'));
```

**Justification:**
- Separates patient-owned ratings from read-only Epic `Procedure` data (zero duplicate procedure/date/provider columns).
- Unique constraint allows idempotent upserts per `(patient_id, fhir_procedure_id)` while allowing distinct patients to rate identical IDs independently.
- Forward `ALTER TABLE` on `pain_management_manual_procedures` respects Flyway migration immutability.

## Decisions

### 1. Ownership Verification & Single-Card HTMX Swap
- `PUT /patient/pain-management/epic-procedures/{fhirProcedureId}/rating` fetches the patient's matched Epic pain procedures via `PainProcedureService`, verifies `{fhirProcedureId}` belongs to the caller, and returns `404` otherwise.
- Both rating endpoints swap only the updated `#pain-procedure-card-*` via `outerHTML` and emit `@template.components.toastOob`.

### 2. Explicit Save Pattern
- Follow the PT relief rating pattern: clicking `Still Active` / `Wore Off` / `No Relief` marks the card dirty and reveals/enables `Save` (with `buttonSpinner` + `hx-disabled-elt`) and neutral `Cancel`.

## Risks / Trade-offs

- **Extra FHIR read on Epic procedure rating save:** Mitigated by keeping ownership verification mandatory so a client cannot invent or hijack another patient's `fhirProcedureId`.
- **No pain delta (`8/10 -> 3/10`) columns in default DDL:** Deferred to Open Decisions below so the table stays lean unless requested.

## Open Decisions to Refine Before Apply

1. **Schema Approval Gate (Mandatory):** Review and approve `V7__create_pain_management_epic_procedure_ratings.sql` DDL above before creating the migration file.
2. **Optional Pain Delta (`pre_pain_score` / `post_pain_score` `0–10`):** Confirm whether to add optional `SMALLINT` pre/post pain scores (matching `PainManagementView.html`'s `8/10 -> 3/10`) or keep to `current_status` + `relief_level` + `relief_duration` + `patient_notes`.
3. **Single-click vs. Explicit `Save` (Default: explicit `Save` + `Cancel`):** Confirm matching the PT relief rating pattern (explicit `Save`) rather than immediate auto-save on click.
