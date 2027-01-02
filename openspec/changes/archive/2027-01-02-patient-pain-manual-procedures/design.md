# Design

## Context

Depends on `patient-pain-procedures-readonly` (Change 2) and adopts all transactional, auditing, observability, Spring-context testing, reuse, and UX guardrails established in `patient-pain-outside-visits` (Change 4, `5953f0f`), `observability-tracing-and-observed-timing` (`f7a4065`), and `spring-context-service-integration-tests` (`aad1840`, `25a348c`, `8f4b198`). Builds on `html/OutsideProcedureCard.html` and `screens/patient-outpatient-pain-manual-logged/PainManagementManualLoggedView.html`, refined during grilling for exact surgical duration tracking, multi-level spinal input, optional clinician attribution, and plain-English `"Entered by you"` badges.

## Goals / Non-Goals

**Goals:**
- Capture structured outside spine procedure history (including MILD, Intracept, and SI joint injections), optional clinician/facility attribution, multi-level anatomy, and exact relief duration so surgeons can spot waning relief across serial injections.
- Merge chronologically newest-first with read-only Epic `Procedure` records while keeping `#pain-procedures` decoupled from `#pain-visits`.
- Enforce short DB-only write transactions, `PESSIMISTIC_WRITE` row locks, ownership-before-validation `404`, atomic non-PHI auditing, `@Observed` timing, strict CSP, and fail-closed resilience.
- Standardize patient-entered badges to plain-English `"Entered by you"` across Pain Procedures, Pain Visits (`#pain-visits` and `#pain-management-summary`), and Physical Therapy.
- Establish a concise living `docs/clinical-and-product-assumptions.md` register for Jefferson surgeons and implementation teams.

**Non-Goals:**
- Rating/status overlays on read-only Epic `Procedure` records or `current_status` / `patient_notes` columns on `pain_management_manual_procedures` (Change 6 / `V7`).
- Adding procedure counts or procedure footer changes to `#pain-management-summary` on `/patient` (only the existing manual-visit badge label updates to `"Entered by you"`).
- Free-text procedure pain deltas (`8/10 -> 3/10`).

## Approved Database Schema (`V6__create_pain_management_manual_procedures.sql`)

```sql
CREATE TABLE pain_management_manual_procedures (
    id                    UUID PRIMARY KEY,
    patient_id            UUID         NOT NULL REFERENCES patients (id),
    procedure_type        VARCHAR(64)  NOT NULL,
    spinal_level          VARCHAR(64),
    laterality            VARCHAR(16),
    procedure_date        DATE         NOT NULL,
    relief_level          VARCHAR(32)  NOT NULL,
    relief_still_active   BOOLEAN      NOT NULL,
    relief_duration_value SMALLINT,
    relief_duration_unit  VARCHAR(16),
    clinic_name           VARCHAR(255),
    performer_name        VARCHAR(255),
    created_at            TIMESTAMPTZ  NOT NULL,
    updated_at            TIMESTAMPTZ  NOT NULL,
    created_by            VARCHAR(255) NOT NULL,
    updated_by            VARCHAR(255) NOT NULL,
    CONSTRAINT chk_pain_management_manual_procedure_duration CHECK (
        (relief_level = 'NO_RELIEF'
            AND relief_still_active = FALSE
            AND relief_duration_value IS NULL
            AND relief_duration_unit IS NULL)
        OR (relief_level <> 'NO_RELIEF'
            AND (
                (relief_still_active = TRUE
                    AND relief_duration_value IS NULL
                    AND relief_duration_unit IS NULL)
                OR (relief_still_active = FALSE
                    AND relief_duration_value IS NULL
                    AND relief_duration_unit IS NULL)
                OR (relief_still_active = FALSE
                    AND relief_duration_value IS NOT NULL
                    AND relief_duration_value > 0
                    AND relief_duration_unit IS NOT NULL)
            ))
    )
);

CREATE INDEX idx_pain_management_manual_procedures_patient_date
    ON pain_management_manual_procedures (patient_id, procedure_date DESC, created_at DESC);
```

**Justification:**
- Surrogate `UUID id` + `patient_id` FK and row-audit columns (`created_at`, `updated_at`, `created_by`, `updated_by`) match `V1`, `V3`/`V4`, and `V5`.
- Structured `(relief_still_active, relief_duration_value, relief_duration_unit)` captures exact relief duration (`Days` / `Weeks` / `Months`), ongoing relief (`Still active`), `"Not sure"` `(FALSE, NULL, NULL)`, and `"No Relief"` `(FALSE, NULL, NULL)` so surgeons can compare duration trends across serial injections.
- `chk_pain_management_manual_procedure_duration` enforces the structural cross-column duration invariant (mirroring `chk_physical_therapy_manual_relief` in `V3`/`V4`) while intentionally omitting rigid `IN (...)` checks on `procedure_type`, `laterality`, `relief_duration_unit`, and positive `relief_level` values so clinical taxonomies can evolve without destructive migrations.
- `spinal_level`, `laterality`, `clinic_name`, and `performer_name` are nullable so patients are never forced to guess anatomy, clinician, or facility details.
- Composite index `(patient_id, procedure_date DESC, created_at DESC)` serves newest-first lookups per patient. Already-applied migrations `V1`–`V5` remain untouched.

## Decisions

### 1. Closed Java Enums & Epic Procedure Keywords
- `PainProcedureType` (9 options):
  - `EPIDURAL_STEROID_INJECTION` (`Epidural Steroid Injection (ESI / TFESI)`)
  - `MEDIAL_BRANCH_BLOCK` (`Medial Branch Block`)
  - `RADIOFREQUENCY_ABLATION` (`Radiofrequency Ablation (RFA)`)
  - `FACET_JOINT_INJECTION` (`Facet Joint Injection`)
  - `SACROILIAC_JOINT_INJECTION` (`Sacroiliac (SI) Joint Injection`)
  - `MILD_PROCEDURE` (`Minimally Invasive Lumbar Decompression (MILD)`)
  - `INTRACEPT_PROCEDURE` (`Basivertebral Nerve Ablation (Intracept)`)
  - `TRIGGER_POINT_OR_OTHER` (`Trigger Point / Other Injection`)
  - `UNSURE` (`Unsure / Other Spine Procedure`)
- `SpinalLaterality`: `LEFT`, `RIGHT`, `BILATERAL` (blank/null displays `"Not specified"` in the select and is omitted on cards).
- `PainReliefLevel`: `SIGNIFICANT` (`Significant (60%+)`), `PARTIAL` (`Partial Relief`), `MINIMAL` (`Minimal`), `NO_RELIEF` (`No Relief`).
- `PainReliefDurationUnit`: `DAYS` (`Days`), `WEEKS` (`Weeks`), `MONTHS` (`Months`).
- `PainProcedureSource`: `EPIC`, `MANUAL`.
- `PainManagementProperties.Procedures.keywords`: append `"Sacroiliac Joint Injection"`, `"Minimally Invasive Lumbar Decompression"`, `"MILD Procedure"`, `"Intracept"`, and `"Basivertebral Nerve Ablation"` (avoiding bare `"MILD"` so unrelated procedures such as `"Mild sedation"` never false-positive).

### 2. Exact Relief Duration, Date Window & Cross-Field Validation
- `procedureDate`: required ISO date in `[1990-01-01, today]` in `outpatientProperties.clinicTimezone()` (matching Epic's all-time `Procedure` lookback while blocking future dates and typo years). Create form defaults `procedureDate` to clinic-local `today`.
- Cross-field duration rules enforced in both form/service validation (`422`) and external `/js/pain-management.js`:
  - When `reliefLevel == NO_RELIEF`: client JS disables and clears duration controls; server requires `reliefStillActive = false`, `reliefDurationValue = null`, and `reliefDurationUnit = null`, rejecting contradictory submissions with `422`.
  - When `reliefLevel` is `SIGNIFICANT`, `PARTIAL`, or `MINIMAL`: patient selects one of three duration modes:
    1. `STILL_ACTIVE` (`Still active`) → `(true, null, null)` (numeric value/unit disabled in JS and rejected if supplied).
    2. `WORE_OFF` (`Wore off after [N] [Days | Weeks | Months]`) → `(false, N, unit)` with unit-specific bounds: `DAYS` `1..365`, `WEEKS` `1..104`, `MONTHS` `1..120` (mild rounding against `today - procedureDate` is intentionally not rejected; documented in `docs/clinical-and-product-assumptions.md`).
    3. `NOT_SURE` (`Not sure`) → `(false, null, null)` so older procedures do not force guesses.
- All optional text fields (`spinalLevel <= 64`, `clinicName <= 255`, `performerName <= 255`) normalize via `FhirAppointments.stripToNull` (Unicode `\p{Z}` / NBSP safe); `spinalLevel` also trims trailing commas/spaces so comma-tokenized entries like `"L4–L5, "` persist cleanly as `"L4–L5"`.

### 3. CSP-Safe Multi-Level Spinal Autocomplete & Quick-Pick Chips
- Backed by `spinal_level VARCHAR(64)` as an optional text `<input>` (fully functional even without JS) enhanced in external `/js/pain-management.js` (zero inline `<script>` or `on*` handlers):
  - **Comma-tokenized trailing-token autocomplete:** As the user types, the dropdown filters against the active trailing comma-separated token across a curated static list of cervical/thoracic/lumbar motion segments (`C2–C3`..`L5–S1`), lumbar/sacral vertebral bodies (`L3`, `L4`, `L5`, `S1` for Intracept), and plain-English regions (`Lower back`, `Neck`, `Mid-back`). Selecting an item replaces the active token and appends `, ` so multiple levels can be entered sequentially (`L4–L5, L5–S1`).
  - **Deduplication:** Existing tokens are deduplicated case-insensitively with `-` and `–` normalized identically.
  - **Quick-pick chips:** Common presets (`L4–L5`, `L5–S1`, `L3–L4`, `C5–C6`, `C6–C7`, `Lower back`, `Neck`) underneath the input toggle tokens in/out with `aria-pressed` state.

### 4. Decoupled Clinic Autocomplete & Paired `performerName` Autofill
- `#pain-procedures` loads independently from `#pain-visits` via `hx-trigger="load"`, so `#pain-procedures` renders its own hidden `#pain-procedure-clinic-suggestions-store` outside `#new-pain-procedure-form` (surviving `422` swaps and inline edits with zero cross-fragment dependency).
- Suggestions deduplicate via `FhirAppointments.normalizeClinicKey` with precedence:
  1. `Epic` — patient's matched Epic `Procedure.location` records (preserving most recent `performerName`).
  2. `Recent` — patient's local PostgreSQL `pain_management_manual_procedures` **and** `pain_management_manual_visits` (preserving most recent clinician/specialist; local DB read only, zero coupling to `#pain-visits` FHIR calls).
  3. `Suggested` — configured `spine.outpatient.pain.suggested-clinics`.
- Combobox markup in `procedureForm.jte` reuses `/js/pain-management.js` (parameterized by `data-pain-clinic-store-id`) including keyboard selection, `focusout` dismissal, and non-destructive paired autofill (`dataset.autofilledValue`) targeting the optional `performerName` input.

### 5. Form UX, `"Entered by you"` Badges, Merging & Scope Boundaries
- `+ Log Outside Procedure` appears in both populated and empty `#pain-procedures` states, toggling a **collapsed-by-default** inline form with concise `Save` and neutral `Cancel` buttons (`hx-disabled-elt` + `@template.components.buttonSpinner()`).
- The 4 relief levels render as styled native `<input type="radio" name="reliefLevel">` pills (accessible, CSP-safe, preserves checked state across `422` swaps without JS).
- Manual procedure cards render inline `Edit` and two-step inline `Delete` (`Confirm Delete` / `Cancel`) reusing existing `[data-pain-delete-*]` event delegation in `/js/pain-management.js`.
- **Friendly patient-entered badge standardization:** Standardize manual-entry badges to **`Entered by you`** across:
  - Pain Procedures (`patient.pain.procedures.source.manual` / shared key),
  - Pain Visits & `#pain-management-summary` (`patient.pain.source.outside=Entered by you`, replacing `Outside Log`),
  - Physical Therapy completed cards, edit form, and manual location autocomplete subtitle (`patient.pt.source.manual=Entered by you` and `patient.pt.form.location_source.manual_entry=Entered by you`, replacing `Manual` / `Manual Entry`).
- **Newest-first merging (`PainProcedureAggregator`):** Merge Epic `Procedure` and local manual procedures newest-first by **clinic-local calendar date descending** (Epic procedures with `performedAt == null` sorted last), breaking same-date ties deterministically: `EPIC` before `MANUAL`, then `performedAt` / `createdAt` descending, then ID ascending.
- `#pain-management-summary` stays visit-focused (no procedure counts or footer changes beyond updating its badge text to `"Entered by you"`).

### 6. Transactional Write Hardening, Auditing, Observability, Mutation Contract & Testing
- **Short DB-only transactions & row locks:** `PainProcedureService` declares a single Spring DI constructor with non-null `TransactionTemplate`, repositories, `AuditService`, `Clock`, and `OutpatientProperties` (no `@Transactional` across FHIR reads). `updateManualProcedure` and `deleteManualProcedure` acquire an ownership-scoped `@Lock(LockModeType.PESSIMISTIC_WRITE)` row lock (`findLockedByIdAndPatientId`) inside `TransactionTemplate` so concurrent deletes cannot be resurrected or double-audited.
- **Atomic non-PHI auditing:** Create/update/delete call `AuditService.recordInCurrentTransaction(AuditEventType, AuditActor, patientUuid, details)` (`Propagation.REQUIRED`) inside the same write `TransactionTemplate` using `AuditActor.fromPrincipal(principal, request.getRemoteAddr())`. Allowlist adds only `procedureId`, `procedureSource`, and `reliefLevel` — dropping `procedureType`, `spinalLevel`, `laterality`, `clinicName`, `performerName`, and duration values.
- **Observability:** Annotate `createManualProcedure`, `updateManualProcedure`, and `deleteManualProcedure` with `@Observed(name = "spine.pain-management.*")`, invoking `loadProcedures` directly on `this` to prevent duplicate nested spans.
- **Mutation response contract & fail-closed resilience:**
  - `GET /patient/pain-management/procedures` and `loadProcedures` fail closed on `FhirDataUnavailableException` (calm `Try Again` banner, never showing manual-only procedures as a complete list).
  - Valid HTMX `POST`/`PATCH`/`DELETE` returns `200` with refreshed `#pain-procedures` + `@template.components.toastOob`. If post-commit FHIR refresh throws `FhirDataUnavailableException`, still emit `@template.components.toastOob` alongside the error/retry fragment.
  - Valid non-HTMX `POST` returns `303 See Other` to `/patient/pain-management`.
  - Validation failures return `422` with `HX-Retarget` (`#new-pain-procedure-form` or `#edit-pain-procedure-form-{id}`) and `HX-Reswap: outerHTML`.
  - `PATCH /{procedureId}` checks ownership **before** input validation so missing or cross-patient IDs always return `404` even on invalid payloads.
- **Testing:** `PainProcedureServiceTest` extends `AbstractWebIntegrationTest` (cached Spring context + Testcontainers PostgreSQL + WireMock + `MutableTestClock`, enforced by `ArchitectureRulesTest`); extract pure merging/sorting/suggestion logic to package-private `PainProcedureAggregator` with fast unit tests (`PainProcedureAggregatorTest`); update `DemoModeDisabledTest` and `HapiFhirContainerIT` for `loadProcedures(UUID, ...)`. Demo Mode leaves `pain_management_manual_procedures` unseeded on startup while persisting live mutations.

### 7. Living Clinical & Product Assumptions Register
- Create concise `docs/clinical-and-product-assumptions.md` organized by clinical area (capturing each demo assumption, rationale, and production verification question for Jefferson spine surgeons / Epic / IT teams — including the `1990-01-01` date floor, exact duration units/bounds and no elapsed-time rejection, `PainProcedureType` options & MILD/Intracept FHIR keywords, free-text vs. structured spinal-level pickers, non-PHI audit allowlist, and key prior Pain/PT assumptions).
- Add a brief reminder in `AGENTS.md` to record new clinical/product assumptions there as future changes are refined.

## Risks / Trade-offs

- **Exact duration vs. future `V7` `current_status`:** Keeping `relief_still_active` in `V6` without adding `current_status` keeps Change 5 cleanly scoped; when refining Change 6 (`V7`), we will reconcile `V7`'s `current_status` cleanly with `relief_still_active` and `relief_level = NO_RELIEF`.
- **Reading `pain_management_manual_visits` for procedure clinic suggestions:** Adds a fast indexed local PostgreSQL read inside `PainProcedureService#loadProcedures` while keeping `#pain-procedures` 100% decoupled from `#pain-visits` FHIR calls.

## Resolved Decisions

1. **Recent-commit standards (Resolved):** Fold all 6 architectural alignments (`TransactionTemplate` + `PESSIMISTIC_WRITE` + ownership-before-validation `404`, atomic `AuditService.recordInCurrentTransaction` with `AuditActor`, `@Observed` write spans, Spring-context `PainProcedureServiceTest` + pure `PainProcedureAggregator`, `FhirAppointments.stripToNull`/`normalizeClinicKey`, `HX-Retarget` `422` + post-commit outage toasts + non-HTMX `303` + shared delete JS).
2. **Procedure types & Epic keywords (Resolved):** 9 `PainProcedureType` options (adding `SACROILIAC_JOINT_INJECTION`, `MILD_PROCEDURE`, and `INTRACEPT_PROCEDURE`), plus adding `"Sacroiliac Joint Injection"`, `"Minimally Invasive Lumbar Decompression"`, `"MILD Procedure"`, `"Intracept"`, and `"Basivertebral Nerve Ablation"` to `PainManagementProperties.Procedures.keywords`.
3. **Exact relief duration & cross-field enforcement (Resolved):** Three duration modes (`Still active`, `Wore off after [N] [Days (1–365) | Weeks (1–104) | Months (1–120)]`, `Not sure`) backed by `(relief_still_active, relief_duration_value, relief_duration_unit)` with server + client JS cross-field enforcement (`NO_RELIEF` disables/clears duration).
4. **Spinal levels UX (Resolved):** Optional `VARCHAR(64)` text input enhanced in `/js/pain-management.js` with multi-level comma-tokenized autocomplete (motion segments, lumbar/sacral vertebral bodies, plain-English regions) and quick-pick toggle chips.
5. **Date floor & assumptions doc (Resolved):** `[1990-01-01, today]` in `clinicTimezone`; concise living `docs/clinical-and-product-assumptions.md` linked from `AGENTS.md`.
6. **Performer & decoupled clinic autocomplete (Resolved):** Optional `performer_name VARCHAR(255)` with non-destructive paired autofill (`dataset.autofilledValue`); self-contained `#pain-procedure-clinic-suggestions-store` from `Epic Procedure` > `Recent` (manual procedures + manual pain visits) > `Suggested`.
7. **UX, friendly badges & scope (Resolved):** Collapsed-by-default form in populated/empty states, native radio relief pills, concise `Save`/`Cancel`, fail-closed on FHIR outage, standardize manual-entry badges to `"Entered by you"` across Pain Procedures, Pain Visits (+ summary), and Physical Therapy; `#pain-management-summary` stays visit-focused; `V6` omits `current_status` and `patient_notes`.
8. **Schema Approval Gate & audit allowlist (Approved):** User explicitly approved `V6__create_pain_management_manual_procedures.sql` DDL above (with `chk_pain_management_manual_procedure_duration`) and strict non-PHI audit allowlist (`procedureId`, `procedureSource`, `reliefLevel`).
