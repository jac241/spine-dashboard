# Spec Delta

## MODIFIED Requirements

### Requirement: Rails-Style Pain Management Shell, Visits, and Summary Endpoints
The system SHALL expose `ROLE_PATIENT` endpoints under `/patient/pain-management`: `GET /patient/pain-management` (instant contextual shell, zero outbound FHIR calls), `GET /patient/pain-management/visits` (HTMX `#pain-visits` fragment, `302` redirect to `/patient/pain-management` on direct non-HTMX requests), and `GET /patient/pain-management/summary` (HTMX `#pain-management-summary` fragment, `302` redirect to `/patient` on direct non-HTMX requests). All routes SHALL resolve patient identity strictly from the server-side `SpineUserPrincipal` via `PatientFhirCallContextResolver` and ignore client-supplied `patientId` parameters.

#### Scenario: Sub-page shell renders instantly with contextual header and Coming Soon roadmap cards
- **WHEN** an authenticated patient requests `GET /patient/pain-management`
- **THEN** the server validates the Epic session via `PatientFhirCallContextResolver` with zero outbound FHIR calls and responds immediately with HTTP `200`, `layout/patient.jte` in contextual mode (`<-` back link to `/patient`, title `Pain Management`, subtitle, sync pill, Sign Out, no 3-tab Demo Care-Phase Switcher), `#pain-visits`, `#pain-procedures`, and `#pain-medications` skeletons carrying `hx-trigger="load"`, a single page-level calm `<noscript>` notice linking back to `/patient`, and zero muted `Coming Soon` cards (`data-pain-coming-soon-section` removed) with zero fabricated clinical data

#### Scenario: Visits and summary endpoints return HTMX fragments and redirect direct browser hits
- **WHEN** an authenticated patient sends `HX-Request: true` to `GET /patient/pain-management/visits` or `GET /patient/pain-management/summary`
- **THEN** the server returns HTTP `200` with the `#pain-visits` or `#pain-management-summary` HTML fragment respectively
- **WHEN** an authenticated patient navigates directly to `GET /patient/pain-management/visits` or `GET /patient/pain-management/summary` without `HX-Request: true`
- **THEN** the server redirects (`302`) to `/patient/pain-management` or `/patient` respectively

#### Scenario: Unauthenticated HTMX calls emit 401 and client patientId is ignored
- **WHEN** an unauthenticated caller sends `HX-Request: true` to any `/patient/pain-management/**` endpoint
- **THEN** the server responds with HTTP `401` and `HX-Redirect: /login`
- **WHEN** an authenticated patient sends `GET /patient/pain-management/visits?patientId=other-patient` with `HX-Request: true`
- **THEN** the server ignores the query parameter and loads data strictly for the session principal's `fhirPatientId`

## ADDED Requirements

### Requirement: Independent Read-Only Pain Medications Endpoint and Slot
The system SHALL expose `GET /patient/pain-management/medications` (`ROLE_PATIENT`, `PatientPainMedicationsController#index`) returning the `#pain-medications` HTMX fragment for `HX-Request: true` and redirecting (`302`) to `/patient/pain-management` otherwise. `shell.jte` SHALL render `#pain-medications` (`hx-trigger="load"`) with no Coming Soon card, resolving identity strictly from the server session and ignoring client `patientId`.

#### Scenario: Shell loads Active Pain Medications independently from Visits and Procedures
- **WHEN** an authenticated patient opens `GET /patient/pain-management`
- **THEN** the instant shell renders `#pain-medications` wired to `hx-get="/patient/pain-management/medications"` (`hx-trigger="load"`) alongside `#pain-visits` and `#pain-procedures` without executing outbound FHIR calls during shell render

#### Scenario: Medication outage isolates failure to `#pain-medications`
- **WHEN** `GET /MedicationRequest?patient={id}&status=active&category=community,discharge` fails with HTTP `500`, `503`, or a timeout
- **THEN** `#pain-medications` renders a calm inline error banner with an HTMX `Try Again` button (`hx-disabled-elt="this"` and spinner) without failing `#pain-visits` or `#pain-procedures` or leaking tokens, PHI, or raw exception text

#### Scenario: Multi-page MedicationRequest search results are collected completely
- **WHEN** `GET /MedicationRequest?patient={id}&status=active&category=community,discharge` returns a paginated FHIR `Bundle` with `link[rel=next]` pages
- **THEN** all `match` entries across pages are collected and deduplicated by resource ID (skipping `include`/`outcome` entries), while `null` pages or blank `next.url` values fail closed to the calm inline error banner

#### Scenario: HTTP 401 invalidates session and direct non-HTMX requests redirect
- **WHEN** `GET /MedicationRequest?patient={id}&status=active&category=community,discharge` returns HTTP `401` (or Epic token is missing/expired)
- **THEN** tokens are purged, the session is invalidated, and the HTMX response returns HTTP `401` with `HX-Redirect: /login?error=session_expired`
- **WHEN** an authenticated patient navigates directly to `GET /patient/pain-management/medications` without `HX-Request: true`
- **THEN** the server redirects (`302`) to `/patient/pain-management`

### Requirement: Configurable Spine Pain Medication Classification and Clinical Safety
`PainMedicationClassifier` SHALL filter active, non-negated (`doNotPerform != true`) `community`/`discharge` `MedicationRequest` resources using configurable `keywords` (including Schedule II opioids) and higher-precedence `exclusions`, excluding inpatient/outpatient orders (including text-only categories), skipping numeric-only displays, and never auto-computing holds. Cards SHALL show title, verbatim dosage, `authoredOn`, and prescriber without badges, pills, or ratings.

#### Scenario: Generic, brand, and Schedule II opioid pain meds match while aspirin combos, blood thinners, and maintenance meds are excluded
- **WHEN** `GET /MedicationRequest?patient={id}&status=active&category=community,discharge` returns `Gabapentin 300 mg`, `Mobic 15 mg`, `Medrol Dosepak`, `Oxycodone 5 mg`, `Oxycodone-Acetaminophen 5 mg-325 mg`, `Apixaban (Eliquis) 5 mg`, `Acetaminophen / Aspirin / Caffeine`, `Dabigatran`, `Enoxaparin`, and `Atorvastatin 20 mg`
- **THEN** only `Gabapentin 300 mg`, `Mobic 15 mg`, `Medrol Dosepak`, `Oxycodone 5 mg`, and `Oxycodone-Acetaminophen 5 mg-325 mg` are displayed while `Apixaban`, aspirin combos, `Dabigatran`, `Enoxaparin`, and `Atorvastatin` are excluded, and zero app-computed hold/stop instructions are generated

#### Scenario: Non-active statuses, doNotPerform negations, inpatient/outpatient categories (including text-only), and proposal/option intents are excluded while active plan intents and 1:1 renewals are preserved
- **WHEN** upstream responses include `completed`, `stopped`, `on-hold`, `cancelled`, `draft`, or `entered-in-error` pain meds, an active `doNotPerform=true` pain med, `inpatient`-only or `outpatient`-only pain meds (including text-only `{"text":"Inpatient"}` without coding codes), `proposal`/`option` intents, an active `plan`-intent pain med, and two separate active `Gabapentin` orders (`100 mg` and `300 mg`)
- **THEN** only the active `plan`-intent pain med and both active `Gabapentin` orders (1:1 without name collapsing) are displayed, ordered by `authoredOn` descending (nulls last) then FHIR ID

#### Scenario: Contained Medication references resolve in memory without GET /Medication reads and numeric-only displays are skipped
- **WHEN** a `MedicationRequest` omits `medicationCodeableConcept` and references `#med1` inside `contained` (with or without `medicationReference.display`), or carries numeric-only `text`/`display` values (such as RxNorm `"310431"`) alongside a human-readable `coding.display`
- **THEN** classification labels and patient-facing display text resolve from `medicationReference.display` and `contained[id=med1].code` in memory without issuing `GET /Medication/{id}`
- **AND** numeric-only display candidates are skipped in favor of the next human-readable label (or omitted when none exist)

#### Scenario: Active Pain Medications cards display authentic FHIR fields without badges, pills, or fabricated ratings
- **WHEN** `Elena Vance` loads `#pain-medications`
- **THEN** the section renders heading `Active Pain Medications` with a count badge when `> 1`, and each card shows medication title, verbatim prescriber dosage instruction (`patientInstruction` preferring over `text`, when present), `authoredOn` date (`tabular-nums`, when present), and prescriber (`requesterDisplay`, when present), with zero `Epic Synced` badges, zero `Active` pills, zero fabricated relief ratings, and zero rating-cycle buttons
- **WHEN** a patient has zero matched active Epic pain medications (such as `Maya Brooks`)
- **THEN** `#pain-medications` displays a calm empty notice (`"No active pain medications synced from Epic"`)
