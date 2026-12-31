# Spec Delta

## MODIFIED Requirements

### Requirement: Stateless Pagination of Completed Physical Therapy Sessions
`GET /patient/physical-therapy/sessions?completed=true&page={n}` (with `HX-Request: true`) SHALL return the next page (default `5`) of merged Epic `fulfilled` and local `physical_therapy_manual_sessions` within `spine.outpatient.pt.lookback-days` (default `180`), sorted newest-first, numbered `Visit #N` down to `Visit #1`, badged `Epic Synced` or `Entered by you`, with an updated `"Show More"` button omitted on the final page.

#### Scenario: First page renders up to 5 newest sessions with Show More count
- **WHEN** an authenticated patient has 12 completed (`fulfilled`) PT appointments in the lookback window and zero manual sessions and loads `GET /patient/physical-therapy/sessions` with `HX-Request: true`
- **THEN** Completed Sessions displays `Visit #12` through `Visit #8` newest-first alongside a `"Show More (7 remaining)"` button targeting `GET /patient/physical-therapy/sessions?completed=true&page=2`

#### Scenario: Merged first page mixes Epic and manual sessions newest-first with Show More count
- **WHEN** an authenticated patient has 12 completed (`fulfilled`) Epic PT appointments and 2 manual PT sessions within the 180-day lookback window and loads `GET /patient/physical-therapy/sessions` with `HX-Request: true`
- **THEN** Completed Sessions displays `Visit #14` through `Visit #10` sorted newest-first across both sources (clinic-local date descending, then start/`created_at` descending, then deterministic ID) with `Epic Synced` or `Entered by you` pills alongside a `"Show More (9 remaining)"` button targeting `GET /patient/physical-therapy/sessions?completed=true&page=2`

#### Scenario: Subsequent page appends next slice and removes Show More on final page
- **WHEN** the patient requests `GET /patient/physical-therapy/sessions?completed=true&page=2` with `HX-Request: true`
- **THEN** the server returns the next 5 sessions and a `"Show More (N remaining)"` button targeting `page=3`
- **WHEN** the patient requests the final page with `HX-Request: true`
- **THEN** the server returns the remaining sessions ending at `Visit #1` with no `"Show More"` button

#### Scenario: Manual sessions older than the lookback window are excluded from pagination
- **WHEN** a patient has a manual session row with `visit_date` older than `today - lookbackDays` in PostgreSQL
- **THEN** that row is excluded from the merged count, numbering, pagination, and latest-rated relief readout

#### Scenario: Invalid or out-of-range page numbers degrade safely
- **WHEN** a caller supplies `page=0`, a negative page, or a page beyond the last slice on `?completed=true&page={n}`
- **THEN** the server treats non-positive values as page `1` and returns an empty slice with no `"Show More"` button beyond the final page

### Requirement: Embedded Client-Side PT Location Autocomplete
Hydrated `GET /patient/physical-therapy/sessions` responses SHALL embed deduplicated `Previous PT Locations` from Epic PT appointments and `physical_therapy_manual_sessions` in the 180-day window (`Epic` winning on normalized clinic name, sorted newest-first, attaching latest therapist). Filtering, selection, and therapist auto-fill SHALL run client-side in external `/js/pt-logging.js` under strict CSP with zero per-keystroke FHIR calls.

#### Scenario: Deduplication prefers Epic entry, sorts newest-first, and auto-fills therapist
- **WHEN** a patient has visits at `"Moss-Magee PT — Center City"` in both Epic (with street address) and a manual session, plus an outside clinic `"Ivy Rehab — South Philly"`
- **THEN** the embedded autocomplete renders `"Moss-Magee PT — Center City"` once with the `Epic` badge and street address alongside `"Ivy Rehab — South Philly"` with the `Recent` badge and `Entered by you` subtitle, ordered by most recent visit date
- **WHEN** the patient focuses the clinic input, types to filter, and selects a suggestion in the browser
- **THEN** `/js/pt-logging.js` filters options client-side with zero network requests, fills `PT Clinic / Location`, and auto-fills `Therapist / Provider` with that clinic's most recent therapist

#### Scenario: Badge reflects suggestion availability and CSP forbids inline scripts
- **WHEN** at least one autocomplete suggestion exists
- **THEN** the `Log PT Session` form displays the `Epic Auto-Fill Ready` badge
- **WHEN** rendered PT HTML templates are inspected
- **THEN** zero inline `<script>` blocks and zero inline `on*` event handler attributes exist
