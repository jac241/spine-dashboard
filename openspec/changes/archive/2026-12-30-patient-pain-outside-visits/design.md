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

## Approved Database Schema (`V5__create_pain_management_manual_visits.sql`)

```sql
CREATE TABLE pain_management_manual_visits (
    id              UUID PRIMARY KEY,
    patient_id      UUID         NOT NULL REFERENCES patients (id),
    visit_date      DATE         NOT NULL,
    visit_time      TIME,
    clinic_name     VARCHAR(255) NOT NULL,
    specialist_name VARCHAR(255),
    notes           VARCHAR(500),
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    created_by      VARCHAR(255) NOT NULL,
    updated_by      VARCHAR(255) NOT NULL
);

CREATE INDEX idx_pain_management_manual_visits_patient_date
    ON pain_management_manual_visits (patient_id, visit_date DESC, created_at DESC);
```

**Justification:**
- Surrogate `UUID id` matches `patients` and `physical_therapy_manual_sessions`; `patient_id` FK enforces server-side tenant isolation.
- **`visit_timing` intentionally omitted:** Storing `UPCOMING`/`PAST` creates a stale second source of truth as calendar days pass, forcing rollover logic, edit-form overrides, and coupled mode/date `422` errors. `visit_date` (plus optional `visit_time`) is the single source of truth; `PainVisitTiming` is a transient enum derived at read/audit time.
- `visit_time` is nullable because patients often recall a date without the exact minute.
- `notes` is capped at `VARCHAR(500)` for brief visit-focus context (never copied into `audit_events.details` or logs).
- Index `(patient_id, visit_date DESC, created_at DESC)` serves chronological reads per patient efficiently.

## Decisions

### 1. Date-Derived Classification, Bounds, Same-Day Rule & Sorting
- Single validation window in `clinicTimezone`: `visit_date` in `[today - 730 days, today + 365 days]` (no same-day clock-time rejection on input; create form defaults `visitDate` to `today`).
- Read-time classification in `clinicTimezone`:
  - `visit_date > today` → `UPCOMING`
  - `visit_date < today` → `PAST`
  - `visit_date == today` → `UPCOMING` if `visit_time == null` or `visit_time >= currentClinicTime`, else `PAST` (matching Epic clock comparison).
- Upcoming manual visits merge chronologically ascending with Epic upcoming Pain visits; timeless manual visits (`visit_time == null`) sort first on their date and display date-only (never fabricating a time).
- Past outside visits render in a dedicated unpaginated `Past Outside Visits` subsection beneath the Upcoming/Referral/Empty block (only when ≥ 1 exists), ordered newest-first (`visit_date DESC, visit_time DESC NULLS LAST, created_at DESC`), with inline `Edit` and two-step `Delete`.

### 2. Purely Embedded Client-Side Clinic Autocomplete
- Deduplicated clinic suggestions built server-side on normalized clinic name (trimmed, lowercased, collapsed whitespace) with precedence **`Epic` > `Recent` > `Suggested`**:
  - `Epic` — patient's Epic Pain visits/referrals (preserving street address and most recent specialist).
  - `Recent` — patient's prior `pain_management_manual_visits` (preserving most recent specialist).
  - `Suggested` — configurable static list `spine.outpatient.pain.suggested-clinics` in `application.properties`, defaulting to `Rothman Orthopaedics — Pain Management`, `Penn Pain Medicine — Tuttleman`, and `Jefferson Pain Center — Center City` (overrideable to empty via env var).
- Honest badges (`Epic`, `Recent`, `Suggested`) — omitting the mockup's `"Hybrid Lookup"`, `"NPI"`, and fake distances.
- External `/js/pain-management.js` handles focus/input filtering, selection, and non-destructive specialist auto-fill (only fills `Specialist / Provider` when the suggestion carries a known specialist, never clearing an already-typed value). Keep a hidden suggestion store outside `#new-pain-visit-form` (matching `pt-location-suggestions-store`) so `422` swaps and inline edits retain autocomplete. Zero inline scripts or per-keystroke external calls.

### 3. Form UX, Card Parity & Uniform Referral Transition
- `+ Outside Visit` is available in **all** visit states (`VISIT_SCHEDULED`, `READY_TO_SCHEDULE`, `NOT_SCHEDULED`), toggling a **collapsed-by-default** inline form (keeping Procedures and Medications above the fold on `/patient/pain-management`).
- No `Upcoming`/`Past Visit` mode toggle — just `Visit Date`, `Time (Optional)`, `Pain Clinic / Location`, optional `Specialist / Provider`, optional `Visit Focus / Notes`, and concise `Save` paired with neutral `Cancel` (matching `AGENTS.md`).
- Upcoming cards badge `Epic Synced` vs `Outside Log`. Manual cards omit hardcoded `"Shared with Dr. Thorne"`, never display the `"Jefferson Pain Management Team"` fallback, and place only `Edit` and two-step `Delete` in the footer.
- Any upcoming visit (Epic or outside) transitions status uniformly to `VISIT_SCHEDULED` and hides any active Jefferson referral card on `#pain-visits` and `#pain-management-summary`; deleting the outside visit immediately restores the referral card.

### 4. `#pain-management-summary` Integration
- `#pain-management-summary` loads fresh via `hx-trigger="load"` when returning to `/patient` (no `hx-swap-oob` target across pages).
- Keeps `Visit Scheduled` / `N Scheduled` status pill, renders a compact `Outside Log` badge next to `"Next Pain Visit"` when the earliest upcoming visit is manual (date-only when `visit_time == null`, omitting blank specialist, always showing clinic name).
- Switches footer sync note from `"Visits synced via Epic Appointment R4"` to `"Synced from Epic · outside visits logged"` whenever ≥ 1 manual outside visit exists (upcoming or past).

### 5. Mutation Response Contract, Ownership-First `404` & Fail-Closed Resilience
- Valid HTMX `POST`/`PATCH`/`DELETE` returns HTTP `200` with refreshed `#pain-visits` + `@template.components.toastOob(...)` targeting `#toast-region`.
- Valid non-HTMX `POST` returns HTTP `303 See Other` redirecting to `/patient/pain-management`.
- Validation failures return HTTP `422` with inline field errors targeted at the form partial (`HX-Retarget` / `HX-Reswap`, never overwriting `#pain-visits`).
- Ownership is verified **before** input validation on `PATCH` so missing or cross-patient `visitId` always returns HTTP `404` without leaking existence via `422`.
- Hard delete uses two-step inline `Confirm Delete` / `Cancel` in `/js/pain-management.js` (no native `window.confirm()`).
- On Epic FHIR outage (`FhirDataUnavailableException`), both `#pain-visits` and `#pain-management-summary` fail closed to the calm `Try Again` banner rather than showing manual-only visits as the complete schedule.

### 6. Clinical Safety, Non-PHI Auditing & Unseeded Demo Mode
- `AuditService` allowlist adds `visitId`, derived `visitTiming` (`UPCOMING` or `PAST`), and `visitSource`; never logs `clinicName`, `specialistName`, or `notes`. Local create/update/delete mutations run inside a short `TransactionTemplate` (with `PESSIMISTIC_WRITE` row locks on update/delete) calling `AuditService.recordInCurrentTransaction` (`Propagation.REQUIRED`) so the row mutation and audit event commit atomically while outbound FHIR reads remain outside the transaction (`AuditService.record` remains `REQUIRES_NEW` for security/failure events).
- Demo Mode startup leaves `pain_management_manual_visits` unseeded while persisting live mutations during demo sessions.

## Risks / Trade-offs

- **Summary card refresh timing:** Because `#pain-management-summary` lives on `/patient` and reloads fresh via `hx-trigger="load"`, navigating back from `/patient/pain-management` always reflects the latest manual visit state without cross-page OOB plumbing.
- **Same-day visit crossing current time:** Deriving `UPCOMING` vs `PAST` from `visit_date` and `visit_time` against `Clock` in `clinicTimezone` means a timed visit scheduled earlier today moves cleanly to `Past Outside Visits` once that time passes, with no background job or stale flag.

## Resolved Decisions

1. **Schema Approval Gate (Approved):** User approved simplified `V5__create_pain_management_manual_visits.sql` DDL (no `visit_timing` column or `CHECK` constraint).
2. **Clinic Autocomplete Source (Resolved):** Purely embedded client-side autocomplete (`Epic` > `Recent` > `Suggested`) with 3 configurable Philadelphia defaults, honest badges, and non-destructive specialist auto-fill; zero external NPI Registry calls.
3. **Date Bounds & Same-Day Rule (Resolved):** `[today - 730d, today + 365d]` single range; no `Upcoming`/`Past Visit` form toggle; `today` with `visit_time == null` or `visit_time >= currentClinicTime` counts as upcoming; timeless upcoming visits sort first and render date-only.
4. **Referral, Form, Summary & Resilience (Resolved):** Uniform `VISIT_SCHEDULED` hides referral while any upcoming visit exists; `+ Outside Visit` in all states with collapsed-by-default form and concise `Save`/`Cancel`; dedicated newest-first `Past Outside Visits` list; `#pain-management-summary` compact `Outside Log` badge + dynamic footer note (no `hx-swap-oob`); fail closed on FHIR outages; drop `"Shared with Dr. Thorne"` and Jefferson team fallback on manual visits.
