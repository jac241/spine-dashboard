# Design

## Context

Depends on `patient-pain-management-visits-readonly` (Change 1). Matches the architecture established by `physical_therapy_manual_sessions` (`V3`/`V4`) and the Stitch mockups `html/OutsidePainVisitCard.html`, `PainManagementEmptyView.html`, and `PainManagementManualLoggedView.html`.

## Goals / Non-Goals

**Goals:**
- Persist outside pain clinic visits locally without writing back to Epic.
- Reuse strict CSP, external JS (`/js/pain-management.js`), `toastOob`, `hx-disabled-elt`, `buttonSpinner`, and non-PHI `AuditService` patterns.
- Keep manual visits cleanly separated from read-only Epic `Appointment` records (`Epic Synced` vs `Outside Log`).

**Non-Goals:**
- Manual outside procedure logging (Change 5) or medication logging (Change 7).
- Live external NPI Registry network calls (deferred unless chosen in Open Decisions below).

## Proposed Database Schema (`V5__create_pain_management_manual_visits.sql`)

```sql
CREATE TABLE pain_management_manual_visits (
    id              UUID PRIMARY KEY,
    patient_id      UUID         NOT NULL REFERENCES patients (id),
    visit_timing    VARCHAR(16)  NOT NULL,
    visit_date      DATE         NOT NULL,
    visit_time      TIME,
    clinic_name     VARCHAR(255) NOT NULL,
    specialist_name VARCHAR(255),
    notes           VARCHAR(500),
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    created_by      VARCHAR(255) NOT NULL,
    updated_by      VARCHAR(255) NOT NULL,
    CONSTRAINT chk_pain_management_manual_visit_timing
        CHECK (visit_timing IN ('UPCOMING', 'PAST'))
);

CREATE INDEX idx_pain_management_manual_visits_patient_date
    ON pain_management_manual_visits (patient_id, visit_date DESC, created_at DESC);
```

**Justification:**
- Surrogate `UUID id` matches `patients` and `physical_therapy_manual_sessions`; `patient_id` FK enforces server-side tenant isolation.
- `visit_timing` distinguishes upcoming scheduled outside visits (merged into `Next Pain Visit` and `#pain-management-summary`) from historical past visits (which confirm logging without displacing upcoming visits).
- `visit_time` is nullable because patients often recall a date without the exact minute.
- `notes` is capped at `VARCHAR(500)` for brief visit-focus context (never copied into `audit_events.details` or logs).
- Index `(patient_id, visit_date DESC, created_at DESC)` serves chronological reads per patient efficiently.

## Decisions

### 1. Embedded Client-Side Clinic Autocomplete (Default)
- Embed deduplicated clinic suggestions built from the patient's Epic Pain visits/referrals and prior `pain_management_manual_visits` (preferring Epic on normalized clinic name), optionally supplemented by a static configured list of local Philadelphia pain clinics in `application.properties` (`spine.outpatient.pain.suggested-clinics`).
- External `/js/pain-management.js` handles focus/input filtering, selection, specialist auto-fill, and `Upcoming` / `Past Visit` timing label updates (`Time (Optional)` vs `Time (If Known)`). Zero inline scripts or per-keystroke HTTP calls.

### 2. Mutation Response & Error Contract
- Valid `POST`/`PATCH`/`DELETE` via HTMX returns HTTP `200` with refreshed `#pain-visits` + `@template.components.toastOob(...)` targeting `#toast-region`.
- Validation failures return HTTP `422` with inline field errors on the form partial (never overwriting the whole section).
- Missing or cross-patient `visitId` returns HTTP `404`.
- Hard delete uses two-step inline `Confirm Delete` / `Cancel` in `/js/pain-management.js`.

### 3. Clinical Safety & Non-PHI Auditing
- `AuditService` allowlist adds `visitId`, `visitTiming`, `visitSource`; never logs `clinicName`, `specialistName`, or `notes`.
- Demo Mode startup leaves `pain_management_manual_visits` unseeded while persisting live mutations during demo sessions.

## Risks / Trade-offs

- **Summary card drift after adding an upcoming outside visit on `/patient/pain-management`:** Mitigated because navigating back to `/patient` reloads `#pain-management-summary` fresh via `hx-trigger="load"`.
- **Ambiguity between `UPCOMING` visit dated in the past:** Validate `visit_date >= today` (clinic timezone) when `visit_timing == UPCOMING`, and `visit_date <= today` when `visit_timing == PAST`.

## Open Decisions to Refine Before Apply

1. **Schema Approval Gate (Mandatory):** Review and approve `V5__create_pain_management_manual_visits.sql` DDL above before creating the migration file.
2. **Clinic Autocomplete Source (Default: embedded Epic + manual + optional configured list):** Confirm whether to keep autocomplete purely embedded (no external network calls, CSP/privacy friendly) or add a backend proxy to the CMS NPI Registry API (note: `html/OutsidePainVisitCard.html` illustrates `NPI` / `Epic` / `Nearby` badges).
3. **Date Bounds (Default: `UPCOMING` `today..today+365d`, `PAST` `today-730d..today`):** Confirm acceptable lower/upper bounds for outside visit dates.
