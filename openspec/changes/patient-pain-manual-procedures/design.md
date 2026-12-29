# Design

## Context

Depends on `patient-pain-procedures-readonly` (Change 2). Mirrors `html/OutsideProcedureCard.html` and the persistence/validation discipline of `physical_therapy_manual_sessions` (application-owned Java enums, no rigid DB `CHECK` on evolving procedure/duration taxonomies).

## Goals / Non-Goals

**Goals:**
- Capture structured outside spine injection history and initial patient-reported relief.
- Merge chronologically with read-only Epic `Procedure` records.
- Enforce strict ownership isolation, validation (`422`), non-PHI auditing, and CSP compliance.

**Non-Goals:**
- Rating/status overlays on read-only Epic `Procedure` records (Change 6).
- Free-text procedure pain deltas (`8/10 -> 3/10`) unless requested in Open Decisions.

## Proposed Database Schema (`V6__create_pain_management_manual_procedures.sql`)

```sql
CREATE TABLE pain_management_manual_procedures (
    id              UUID PRIMARY KEY,
    patient_id      UUID         NOT NULL REFERENCES patients (id),
    procedure_type  VARCHAR(64)  NOT NULL,
    spinal_level    VARCHAR(64),
    laterality      VARCHAR(16),
    procedure_date  DATE         NOT NULL,
    relief_duration VARCHAR(32)  NOT NULL,
    relief_level    VARCHAR(32)  NOT NULL,
    clinic_name     VARCHAR(255),
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    created_by      VARCHAR(255) NOT NULL,
    updated_by      VARCHAR(255) NOT NULL
);

CREATE INDEX idx_pain_management_manual_procedures_patient_date
    ON pain_management_manual_procedures (patient_id, procedure_date DESC, created_at DESC);
```

**Justification:**
- Surrogate `UUID id` + `patient_id` FK match existing tables.
- Enum columns (`procedure_type`, `laterality`, `relief_duration`, `relief_level`) intentionally omit rigid SQL `CHECK` constraints so future clinical options do not require destructive migrations; closed Java enums enforce validation at the application boundary.
- `spinal_level`, `laterality`, and `clinic_name` are nullable so patients can log an injection even if they do not recall exact anatomy or facility name.
- Index supports newest-first merging per patient.

## Decisions

### 1. Closed Java Enums
- `PainProcedureType`: `EPIDURAL_STEROID_INJECTION`, `MEDIAL_BRANCH_BLOCK`, `RADIOFREQUENCY_ABLATION`, `FACET_JOINT_INJECTION`, `TRIGGER_POINT_OR_OTHER`, `UNSURE`.
- `SpinalLaterality`: `LEFT`, `RIGHT`, `BILATERAL` (blank/null maps to "Not specified").
- `PainReliefDuration`: `STILL_ACTIVE`, `ONE_TO_TWO_WEEKS`, `THREE_TO_FOUR_WEEKS`, `ONE_TO_THREE_MONTHS`, `WORE_OFF_DAYS`, `NONE`.
- `PainReliefLevel`: `SIGNIFICANT` (`Significant (60%+)`), `PARTIAL` (`Partial Relief`), `MINIMAL` (`Minimal`), `NO_RELIEF` (`No Relief`).

### 2. Form & UX Behavior
- Inline `+ Log Outside Procedure` form pairs `Save` with neutral `Cancel`, includes `hx-disabled-elt` + `buttonSpinner`, defaults `procedureDate` to today (clinic timezone), and leaves other fields unset until chosen.
- Successful create/update/delete emits `@template.components.toastOob`.

## Risks / Trade-offs

- **Clinical recall accuracy:** `UNSURE` procedure type and nullable `spinal_level`/`laterality`/`clinic_name` prevent forcing patients to guess anatomy.
- **No `current_status` column in `V6`:** `relief_duration` includes `STILL_ACTIVE`; Change 6 will add nullable `current_status` cleanly via forward `ALTER TABLE` in `V7` (never editing applied `V6`).

## Open Decisions to Refine Before Apply

1. **Schema Approval Gate (Mandatory):** Review and approve `V6__create_pain_management_manual_procedures.sql` DDL above before creating the migration file.
2. **Procedure Date Lower Bound (Default: no strict 180-day limit, e.g., `1990-01-01..today` or `today-10y..today`):** Confirm acceptable past-date bound for historical spinal injections.
3. **Clinic Name Autocomplete (Default: reuse plain text input or embedded clinic suggestions from Change 4):** Confirm whether `clinic_name` should attach the same embedded autocomplete from `/js/pain-management.js`.
4. **Exact Enum Labels:** Confirm the 6 `PainProcedureType` options (especially adding `UNSURE` beyond the 5 options in `OutsideProcedureCard.html`).
