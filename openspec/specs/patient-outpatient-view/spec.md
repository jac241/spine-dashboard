# patient-outpatient-view Specification

## Purpose

Delivers the mobile-first Patient Outpatient Spine Care experience at `GET /patient` with MyChart WebView-ready HTMX loading, concurrent Epic FHIR R4 reads across `Appointment`, `Practitioner`, `PractitionerRole`, `Location`, and `ServiceRequest`, configurable spine classification with PT/Pain exclusions, a surgery-free-unless-scheduled status banner, chronological Spine Visits cards, Coming Soon roadmap placeholders, and offline `dev,mock` fixtures.

## Requirements

### Requirement: Mobile-First Patient Shell and Demo Care-Phase Switcher
The patient portal SHALL use a dedicated mobile-first layout (`layout/patient.jte`, centered `max-w-md` container) anchored by a Jefferson Deep Navy sticky header. On the top-level `/patient` view, the header SHALL be branded `MyJeffersonHealth` and `Spine Care` (without mentioning "Surgery"), display a sync pill (`MyChart Synced` for Epic sessions, `Demo Mode` for demo persona sessions), omit any header Refresh button (slots auto-load via `hx-trigger="load"` and inline error states retain their HTMX `Try Again` buttons), and include a CSRF-protected Sign Out action (`POST /logout`). On contextual sub-pages (such as `/patient/physical-therapy/sessions`), `layout/patient.jte` SHALL support a contextual detail header (`<-` back link to `/patient`, page title + subtitle, sync pill, and Sign Out, omitting any header Refresh button) and SHALL omit the 3-tab Demo Preview switcher. When `spine.ui.demo-phase-switcher-enabled` is `true` (defaulting to `${spine.demo.enabled:true}` in both `dev` and `prod`, and still independently overridable via `SPINE_UI_DEMO_PHASE_SWITCHER_ENABLED`), the top-level `/patient` header SHALL display a clearly labeled 3-tab Demo Preview switcher (`Demo Mode · Preview Care Phases`) with `Outpatient` active and `Pre-Op` and `Post-Op` disabled and badged `Soon` (no Surgery tab). Rendered pages SHALL contain zero external CDN URLs, comply with strict CSP (no inline `<script>` or `onclick` handlers), and resolve static assets via `PageContext.assets().url(...)`.

#### Scenario: Patient shell uses Spine Care branding, sync pill, refresh, and CSP-safe assets
- **WHEN** an authenticated `ROLE_PATIENT` user loads `GET /patient`
- **THEN** the response renders `layout/patient.jte` branded `MyJeffersonHealth` / `Spine Care` without the word "Surgery" in the header, includes a sync pill matching the session origin (`MyChart Synced` or `Demo Mode`), omits the header Refresh button (relying on `hx-trigger="load"` and inline `Try Again` buttons on error banners), includes a CSRF-protected `POST /logout` form, uses only app-served fingerprinted or dev static assets, and contains no inline scripts or event handlers

#### Scenario: Demo Preview phase switcher follows spine.demo.enabled by default and remains overridable
- **WHEN** `GET /patient` is rendered under `dev` or `prod` with default configuration (`spine.demo.enabled=true`) or `spine.ui.demo-phase-switcher-enabled=true`
- **THEN** the header displays the clearly labeled Demo Preview switcher with 3 tabs (`Outpatient` active, `Pre-Op` disabled with `Soon`, `Post-Op` disabled with `Soon`, and no `Surgery` tab)
- **WHEN** `GET /patient` is rendered with `spine.demo.enabled=false` (or `spine.ui.demo-phase-switcher-enabled=false`)
- **THEN** the Demo Preview switcher is omitted from the rendered HTML

#### Scenario: Contextual sub-page header omits the Demo Preview switcher
- **WHEN** an authenticated patient opens a sub-page using `layout/patient.jte` in contextual mode (such as `/patient/physical-therapy/sessions`)
- **THEN** the header renders the back link to `/patient`, page title and subtitle, sync pill, and Sign Out form (with no header Refresh button), and omits the 3-tab Demo Preview switcher even when `spine.ui.demo-phase-switcher-enabled=true`

### Requirement: Instant Shell Skeleton and HTMX Content Loading for WebView Resilience
`GET /patient` SHALL render the mobile-first patient shell immediately with the authenticated patient's `displayName` inside `#patient-status-banner`, static muted **Coming Soon** roadmap cards, and an accessible loading skeleton inside `#spine-visits` configured with `hx-get="/patient/spine-visits"` and `hx-trigger="load"` (plus a `<noscript>` fallback link to `/patient/spine-visits`). `GET /patient/spine-visits` SHALL require `ROLE_PATIENT`, resolve patient identity strictly from the server-side `SpineUserPrincipal` (never accepting a client-supplied `patientId`), read the Epic access token server-side from `OAuth2AuthorizedClientRepository` for Epic-authenticated sessions, return the Spine Visits HTML fragment paired with an out-of-band `hx-swap-oob="true"` `#patient-status-banner` when `HX-Request: true` is present, and return a full progressively enhanced page inside `layout/patient.jte` when `HX-Request` is absent. Any upstream HTTP `401` (or missing/expired server-side OAuth2 token on an Epic session) SHALL raise `FhirUnauthorizedException` so tokens are purged, the session is invalidated, and the HTMX response returns HTTP `401` with `HX-Redirect: /login?error=session_expired`. A non-`401` failure of the primary clinic `Appointment` fetch SHALL return a calm patient-friendly inline error banner inside `#spine-visits` with an explicit HTMX `Try Again` button (`hx-get="/patient/spine-visits"`), leaking no tokens, PHI, or raw exception messages.

#### Scenario: Initial shell renders immediately and triggers HTMX Spine Visits load
- **WHEN** an authenticated patient requests `GET /patient`
- **THEN** the response returns HTTP `200` immediately with the patient's `displayName` inside `#patient-status-banner`, static muted Coming Soon roadmap cards, an accessible loading skeleton inside `#spine-visits` carrying `hx-get="/patient/spine-visits"` and `hx-trigger="load"`, and no outbound FHIR calls executed during the shell render

#### Scenario: Direct non-HTMX request progressively enhances to full page
- **WHEN** an authenticated patient requests `GET /patient/spine-visits` without `HX-Request: true`
- **THEN** the server responds with HTTP `200` and a full HTML document wrapped in `layout/patient.jte`, containing `#patient-status-banner` without `hx-swap-oob`, the Spine Visits section, and the Coming Soon roadmap cards

#### Scenario: Resource rejects unauthorized calls and ignores client patientId parameters
- **WHEN** an unauthenticated user sends `HX-Request: true` to `GET /patient/spine-visits`
- **THEN** the server responds with HTTP `401` and `HX-Redirect: /login`
- **WHEN** an authenticated patient sends `GET /patient/spine-visits?patientId=other-patient`
- **THEN** the server ignores the query parameter and loads data strictly for the session principal's `fhirPatientId`

#### Scenario: Upstream 401 or missing Epic token triggers session invalidation and HX-Redirect
- **WHEN** an Epic-authenticated patient requests `GET /patient/spine-visits` with `HX-Request: true` and either the server-side `OAuth2AuthorizedClient` is missing or any outbound Epic FHIR call returns HTTP `401`
- **THEN** the server purges stored OAuth2 tokens, invalidates the HTTP session, and returns HTTP `401` with header `HX-Redirect: /login?error=session_expired`

#### Scenario: Non-401 primary Appointment outage renders calm inline retry banner
- **WHEN** the primary `Appointment` search fails with HTTP `500`, `503`, or a network timeout
- **THEN** `GET /patient/spine-visits` renders an inline patient-friendly error banner inside `#spine-visits` with an HTMX `Try Again` button targeting `#spine-visits` (plus an OOB `#patient-status-banner` clearing loading state) and does not include raw exception text, stack traces, or tokens

### Requirement: Concurrent Live Epic FHIR R4 Outpatient Read Strategy
All outbound outpatient FHIR reads SHALL route through a single `FhirOutpatientGateway` implementation (`HapiFhirOutpatientGateway`) — never directly from controllers and without duplicate mock gateway implementations or service-level `switch`/`ObjectProvider` wiring. `FhirOutpatientGateway` SHALL expose five focused single-resource/search operations (`fetchAppointments`, `fetchPractitioner`, `fetchPractitionerRoles`, `fetchLocation`, `fetchActiveReferrals`), each accepting an immutable `FhirCallContext` (`FhirCallContext.epic(bearerToken)` or `FhirCallContext.demo()`). `HapiFhirOutpatientGateway` SHALL construct lightweight per-call `IGenericClient` instances via `FhirClientFactory` (`spine.fhir.base-url` with `BearerTokenAuthInterceptor` for `EPIC`; `spine.demo.fhir-base-url` with no `Authorization` header for `DEMO`), extract bundle resources via `BundleUtil.toListOfResourcesOfType(...)` (safely ignoring Epic `OperationOutcome` entries inside search `Bundle`s), map HTTP `404` on single-resource reads (`Practitioner`, `Location`) to `Optional.empty()`, and map HTTP `401` to `FhirUnauthorizedException`. `OutpatientCareService` SHALL inject a single `FhirOutpatientGateway` bean via a single constructor, accept `FhirCallContext` per request, pass it explicitly into JDK 27 `StructuredTaskScope` (JEP 533) virtual threads, and run the three concurrent stages with scoped timeouts (`fhirProperties.socketTimeout()`) and `Joiner.awaitAllSuccessfulOrThrow(...)`:
- Stage 1: Concurrently fetch `GET /Appointment?patient={id}&service-category=appointment&status=booked,arrived,checked-in&date=ge{today}` and `GET /Appointment?patient={id}&service-category=surgery&status=booked,arrived,checked-in&date=ge{today}`, using the clinic timezone date for `{today}`.
- Stage 2: For unique practitioner references across Stage 1 candidate appointments, concurrently fetch both `GET /Practitioner/{id}` and `GET /PractitionerRole?practitioner={id}` (deduplicated per practitioner ID), falling back to `participant.actor.display` if `Practitioner.Read` returns `Optional.empty()` (HTTP `404`) or omits a name.
- Stage 3: Run `SpineVisitClassifier` and the `Clock` window filter first; if one or more upcoming Spine Visits match, concurrently fetch `GET /Location/{id}` (deduplicated per location ID) only for matched Spine Visits; if zero upcoming Spine Visits match, call `GET /ServiceRequest?patient={id}&status=active` to detect an active spine referral.

HTTP `404` single-resource reads (`Optional.empty()`) and `OperationOutcome` bundle warning entries SHALL be handled cleanly without failing the page, while any HTTP `401` cancels siblings and propagates as `FhirUnauthorizedException` and any other failed or timed-out stage call cancels siblings and raises `OutpatientDataUnavailableException` (rendering the calm inline `Try Again` banner).

#### Scenario: Stage 1 and Stage 2 run concurrently with deduplicated provider reads
- **WHEN** a patient has two upcoming appointments with the same practitioner and one additional appointment with a second practitioner
- **THEN** `OutpatientCareService` uses `StructuredTaskScope` to query `service-category=appointment` and `service-category=surgery` concurrently in Stage 1, and invokes `fetchPractitioner` and `fetchPractitionerRoles` exactly once per unique practitioner ID in Stage 2

#### Scenario: Stage 3 location reads run only for matched Spine Visits
- **WHEN** a patient's appointment search returns one PCP appointment, one PT appointment, and one matched Spine Visit at distinct locations
- **THEN** `fetchLocation` (`GET /Location/{id}`) is invoked only for the matched Spine Visit's location and not for the PCP or PT locations

#### Scenario: Stage 3 ServiceRequest query is skipped when Spine Visits exist and runs when empty
- **WHEN** at least one upcoming appointment matches the Spine Visit rules
- **THEN** `fetchActiveReferrals` (`GET /ServiceRequest`) is not called
- **WHEN** zero upcoming appointments match the Spine Visit rules
- **THEN** `fetchActiveReferrals` (`GET /ServiceRequest?patient={id}&status=active`) is queried to detect an active spine referral

#### Scenario: 404 single-resource reads and OperationOutcome entries succeed; non-401 stage errors fail fast
- **WHEN** a search `Bundle` includes an Epic `OperationOutcome` warning entry or a single-resource `Practitioner`/`Location` read returns HTTP `404`
- **THEN** `HapiFhirOutpatientGateway` safely ignores `OperationOutcome` entries and maps `404` single-resource reads to `Optional.empty()` so `OutpatientCareService` completes the outpatient view (falling back to `participant.actor.display` for missing practitioner names)
- **WHEN** any concurrent stage sub-call fails with a non-`401` error (such as HTTP `500`/`503`) or times out
- **THEN** `Joiner.awaitAllSuccessfulOrThrow(...)` cancels in-flight siblings and throws `OutpatientDataUnavailableException`, rendering the calm inline `Try Again` banner

#### Scenario: HTTP 401 in any sub-call cancels siblings immediately and invalidates session
- **WHEN** any concurrent sub-call (`Practitioner`, `PractitionerRole`, `Location`, `ServiceRequest`, or `surgery` search) returns HTTP `401`
- **THEN** the `StructuredTaskScope` `Joiner` cancels in-flight sibling subtasks immediately and throws `FhirUnauthorizedException` directly to invalidate the user's session

#### Scenario: Single HAPI gateway routes Epic and Demo contexts independently via FhirClientFactory
- **WHEN** `OutpatientCareService` is invoked with `FhirCallContext.epic(token)` vs. `FhirCallContext.demo()` on the same server instance
- **THEN** `EPIC` executes all 3 stages against `spine.fhir.base-url` with a bearer token and `DEMO` executes all 3 stages against `spine.demo.fhir-base-url` with no `Authorization` header through the single `HapiFhirOutpatientGateway`

### Requirement: Configurable Spine Visit, Surgery, and Referral Classification
The system SHALL classify clinic appointments, scheduled surgeries, and active referrals using configurable OR-match lists (`spine.outpatient.classification.*`) evaluated against location/department name or ID, `PractitionerRole.specialty`, `Appointment.specialty`, `Appointment.serviceType`, and practitioner ID/name (plus `ServiceRequest.code`, `category`, and `performer.display` for referrals). It SHALL apply a higher-precedence exclusion list (defaulting to `Physical Therapy`, `PT`, `Occupational Therapy`, `Pain Management`, `Pain Center`, `Anesthesiology`, `PM&R`, `PMR`, `Physical Medicine`, and `Physiatry`) uniformly across clinic visits, surgeries, and referrals so PT, Pain Management, and PM&R injection visits or referrals never appear as Spine Visits or spine surgeries. Sandbox/demo classification overrides SHALL be supported through explicit configuration properties or environment variables without any blind match-all switch.

#### Scenario: Higher-precedence PT and Pain exclusions prevent leakage
- **WHEN** an appointment or referral matches a spine keyword (e.g., `"Moss-Magee Spine PT"`, `"Spine Pain Management"`, or `"Jefferson Spine PM&R — Injection"`) while also matching an exclusion term (`"Physical Therapy"`, `"PT"`, `"Pain Management"`, `"PM&R"`, `"PMR"`, `"Physical Medicine"`, or `"Physiatry"`)
- **THEN** the classifier excludes the item from Spine Visits, spine surgeries, and active spine referrals

#### Scenario: Non-spine scheduled surgery is ignored by the status banner
- **WHEN** `Appointment?service-category=surgery` returns an upcoming cataract surgery that does not match the spine classification rules
- **THEN** the banner does not enter `Surgery Scheduled` and reflects only the patient's outpatient spine status

#### Scenario: Explicit sandbox overrides match test patient clinic appointments
- **WHEN** `spine.outpatient.classification.*` includes explicit sandbox department, location ID, specialty, or practitioner entries matching a test appointment
- **THEN** that appointment is classified as a Spine Visit without enabling a blind match-all flag

### Requirement: Appointment Time Window, Clinic Timezone, and Telehealth Handling
The system SHALL retain appointments whose status is `booked`, `arrived`, or `checked-in` (excluding `cancelled`, `noshow`, `fulfilled`, and `entered-in-error`) and whose effective end time (`Appointment.end`, or `Appointment.start + 60 minutes` when `end` is absent) is strictly after the current `Clock` instant, sorted chronologically ascending by `start`. Display dates and times SHALL be formatted in the configurable clinic timezone (`spine.outpatient.clinic-timezone`, defaulting to `America/New_York`). When `Location.address` has no physical street address or telehealth/virtual indicators are present on the appointment or location, `"Open in Maps"` SHALL be suppressed and `"Video / Telehealth Visit"` SHALL be shown when telehealth is detected. Readable plain-text clinic addresses and phone numbers SHALL always be rendered directly on cards so WebView users are never dependent on external link handlers.

#### Scenario: Same-day visit remains visible until its effective end time passes
- **WHEN** a `booked` or `checked-in` Spine Visit started 30 minutes before the current `Clock` instant and has no explicit `end` time (effective end `start + 60m`)
- **THEN** the visit remains visible on the Spine Visits card
- **WHEN** a Spine Visit's `end` time (or `start + 60m`) has already passed relative to `Clock`
- **THEN** the visit is omitted from upcoming Spine Visits

#### Scenario: Telehealth visit suppresses Open in Maps and shows telehealth label
- **WHEN** a matched Spine Visit indicates video/telehealth or lacks a physical street address
- **THEN** the card omits the `"Open in Maps"` link and displays `"Video / Telehealth Visit"` when telehealth is detected

#### Scenario: Times render in configured clinic timezone
- **WHEN** an appointment starts at a UTC instant during Eastern Standard Time or Eastern Daylight Time
- **THEN** the rendered date, time, phone number, and referral date reflect `America/New_York` (or the configured `spine.outpatient.clinic-timezone`) using tabular label typography (`font-label` with `tabular-nums`, matching the updated Stitch design mockups rather than `font-mono`)

### Requirement: Patient-Friendly Status Banner Without Premature Surgery Messaging
The top patient banner SHALL display the authenticated patient's display name alongside a pure scheduling status pill and patient-friendly sub-line (no `Condition` or diagnosis text). It SHALL never mention the word "surgery" unless at least one upcoming `service-category=surgery` appointment matches the spine classification rules:
- Matching upcoming spine surgery: pill `Surgery Scheduled`, sub-line *"Your spine surgery is scheduled for `<date>`."*
- No matching spine surgery and one upcoming Spine Visit: pill `Visit Scheduled`, sub-line *"Your next spine visit is on `<date>`."*
- No matching spine surgery and multiple upcoming Spine Visits: pill `Visit Scheduled`, sub-line *"You have `<N>` upcoming spine visits — next on `<date>`."*
- Zero upcoming Spine Visits and an active matching spine referral: pill `Ready to Schedule`, sub-line *"You have an active spine referral. Call to schedule your visit."*
- Zero upcoming Spine Visits and no active matching spine referral: pill `Outpatient Care`, sub-line *"You have no upcoming spine visits scheduled."*

#### Scenario: Scheduled clinic visit banner never mentions surgery
- **WHEN** a patient has 2 upcoming Spine Visits and zero matching spine surgeries
- **THEN** the banner shows `Visit Scheduled` and *"You have 2 upcoming spine visits — next on `<date>`."* and the rendered outpatient page contains no occurrence of the word "surgery"

#### Scenario: Matching spine surgery displays Surgery Scheduled banner
- **WHEN** a patient has an upcoming `service-category=surgery` appointment matching the spine classification rules
- **THEN** the banner shows `Surgery Scheduled` and *"Your spine surgery is scheduled for `<date>`."*

#### Scenario: Unscheduled referral and empty state banners use patient-friendly copy
- **WHEN** a patient has zero upcoming Spine Visits and an active matching spine referral
- **THEN** the banner shows `Ready to Schedule` and *"You have an active spine referral. Call to schedule your visit."* with no mention of surgery
- **WHEN** a patient has zero upcoming Spine Visits and no active matching spine referral
- **THEN** the banner shows `Outpatient Care` and *"You have no upcoming spine visits scheduled."* with no mention of surgery

### Requirement: Spine Visits Card, Referral Fallback, PreCheck-In, Coming Soon Roadmap, and Mock Fixtures
For scheduled patients, the **Spine Visits** section SHALL list every upcoming matched visit chronologically with date/time, clinician name and role/specialty (supporting surgeons, PAs, and NPs), clinic name and plain-text street address (when physical), visit type/reason, `"Open in Maps"` (`https://maps.google.com/?q=...` with `target="_blank" rel="noopener noreferrer"`) when a physical street address exists, and `MyChart PreCheck-In` on `booked` visits (rendering calm non-link text *"PreCheck-In available in MyChart"* when `spine.mychart.portal-url` is blank, rendering an external link when configured, and hiding it when `status` is `arrived` or `checked-in`). When zero upcoming Spine Visits exist and one or more active matching spine referrals exist, it SHALL display the most recently authored referral (`authoredOn` descending) with referring clinician, target clinic/provider, and a `"Call to Schedule"` `tel:` button displaying the plain-text phone number (location/clinic phone or configurable `spine.outpatient.scheduling-phone`, defaulting to `1-800-JEFF-NOW` / `18005333669`). When neither visits nor referrals exist, it SHALL render a calm empty state with the configurable `"Call to Schedule"` CTA. Below Spine Visits, the view SHALL render a live `#pt-summary` HTMX slot loaded independently from `GET /patient/physical-therapy/summary` (linking to `/patient/physical-therapy/sessions` across all four PT states), followed by muted **Coming Soon** placeholder cards for **Pain Management** and **Symptom & Pain Mapper** containing brief descriptions and zero fake clinical data. When demo mode reads from the seeded HAPI FHIR R4 demo server, live `SpineVisitClassifier` filtering SHALL produce:
- `Elena Vance` (`mock-elena-vance`): 2 upcoming Spine Visits (`Dr. Marcus Thorne, MD` with physical address + `Maya Patel, PA-C` telehealth) and `Visit Scheduled` banner with zero mention of "surgery", after filtering out Primary Care, PT (upcoming and completed), Pain Management, `cancelled` visits, and non-spine Ophthalmology surgery.
- `Jordan Ellis` (`mock-jordan-ellis`): 0 upcoming Spine Visits and newest active Neurosurgery Spine referral (`Ready to Schedule`), after filtering out the Primary Care visit, excluded Moss-Magee Spine PT referral, and `completed` referral.
- `Robert Chen` (`mock-robert-chen`): `Surgery Scheduled` banner for upcoming spine surgery plus 1 matched pre-op spine visit, after filtering out non-spine Ophthalmology surgery, PT, and Primary Care visits.
- `Maya Brooks` (`mock-maya-brooks`): 1 upcoming Spine Visit (`Dr. Marcus Thorne, MD`) and `Visit Scheduled` banner with zero mention of "surgery", alongside a zero-PT summary state (`Not Scheduled`, `0` visits).

#### Scenario: Scheduled Spine Visits card shows MD and PA visits with PreCheck-In default text after live HAPI filtering
- **WHEN** `Elena Vance` loads `/patient/spine-visits` via the seeded HAPI demo FHIR server with `spine.mychart.portal-url` blank
- **THEN** Primary Care, PT (upcoming and completed), Pain Center, `cancelled`, and Ophthalmology surgery records are filtered out, the banner shows `Visit Scheduled` with no mention of "surgery", Spine Visits renders 2 chronological visits (`Dr. Marcus Thorne, MD` with plain-text address and `"Open in Maps"`, and `Maya Patel, PA-C` telehealth), `"PreCheck-In available in MyChart"` renders as non-link text on `booked` visits, and muted `"Coming Soon"` cards for Pain Management and Symptom & Pain Mapper render below

#### Scenario: Patient home renders live PT summary slot alongside muted Pain and Symptom cards
- **WHEN** an authenticated patient loads `GET /patient` (or non-HTMX `GET /patient/spine-visits`)
- **THEN** the page includes `#pt-summary` wired to `hx-get="/patient/physical-therapy/summary"` (`hx-trigger="load"`) and omits the old muted Physical Therapy placeholder card, while Pain Management and Symptom & Pain Mapper remain muted `"Coming Soon"` cards

#### Scenario: Unscheduled referral card selects newest spine referral after filtering PT and completed referrals
- **WHEN** `Jordan Ellis` loads `/patient/spine-visits` via the seeded HAPI demo FHIR server (or a patient has multiple active matching spine referrals and no upcoming Spine Visits)
- **THEN** the Primary Care appointment, newer PT referral, and `completed` referral are ignored, and Spine Visits displays the newest active Neurosurgery Spine referral with referring clinician, target clinic/provider, and a `"Call to Schedule"` `tel:` link showing the plain-text phone number

#### Scenario: Surgery persona displays Surgery Scheduled banner after filtering non-spine surgery and PT noise
- **WHEN** `Robert Chen` loads `/patient/spine-visits` via the seeded HAPI demo FHIR server
- **THEN** the banner shows `Surgery Scheduled` for the upcoming spine surgery, ignores the Ophthalmology surgery, and displays the matched pre-op spine visit while filtering out PT and Primary Care appointments

#### Scenario: No-PT persona displays scheduled Spine Visit alongside empty PT summary
- **WHEN** `Maya Brooks` loads `/patient` and its HTMX slots via the seeded HAPI demo FHIR server
- **THEN** Spine Visits renders 1 upcoming Spine Visit (`Dr. Marcus Thorne, MD`) with `Visit Scheduled` and `#pt-summary` displays `Not Scheduled` with `0` visits and a link to `/patient/physical-therapy/sessions`

#### Scenario: Empty state still gives patients a scheduling phone CTA
- **WHEN** a patient has zero upcoming Spine Visits and zero active matching spine referrals
- **THEN** the Spine Visits section displays a calm empty state with the configurable `"Call to Schedule"` `tel:` link and plain-text phone number

#### Scenario: Configured MyChart portal URL turns PreCheck-In into an external link only for booked visits
- **WHEN** `spine.mychart.portal-url` is configured and a Spine Visit has status `booked`
- **THEN** PreCheck-In renders as an external link (`target="_blank" rel="noopener noreferrer"`) to the configured URL
- **WHEN** a Spine Visit has status `arrived` or `checked-in`
- **THEN** PreCheck-In is hidden

### Requirement: Shared FHIR Visit Classification and Upcoming Visit Card Contract
Outpatient Spine Visits SHALL delegate appointment, referral, specialty-label, and telehealth classification to the shared `FhirVisitClassificationRules` and `FhirVisitClassifier` in `edu.jefferson.spine.fhir` (with `role.roles()` and `appointment.appointmentType()` inclusion matching disabled to preserve exact existing Spine matching behavior), delegate its 3-stage upcoming-visit + conditional-referral enrichment pipeline to shared `FhirAppointmentLoader` / `FhirAppointments` helpers, and render upcoming visit cards through the shared `patient/components/upcomingVisitCard.jte` partial with zero externally observable change.

#### Scenario: Spine Visit classification preserves exact inclusion and exclusion behavior
- **WHEN** `SpineVisitClassifier` evaluates clinic appointments, scheduled surgeries, and active referrals through `FhirVisitClassifier`
- **THEN** matching results are identical to pre-refactor behavior (matching `role.specialties()` without expanding to `role.roles()`, matching `appointment.serviceTypes()` without expanding to `appointment.appointmentType()`, matching exact `locationIds`/`practitionerIds`, and giving exclusions higher precedence)

#### Scenario: Spine Visits card renders identically via shared JTE partial
- **WHEN** `GET /patient/spine-visits` renders an in-person or telehealth upcoming Spine Visit
- **THEN** the rendered HTML preserves clinician name, specialty, formatted date/time (`font-label` + `tabular-nums`), clinic name, plain-text street address, clickable phone link, visit summary, telehealth pill, `Open in Maps` link, and `MyChart PreCheck-In` behavior

### Requirement: Live Pain Management Summary Slot on Patient Home
`GET /patient` and non-HTMX `GET /patient/spine-visits` SHALL render the live `#pain-management-summary` HTMX slot (`hx-get="/patient/pain-management/summary"`, `hx-trigger="load"`, calm `<noscript>` fallback linking to `/patient/pain-management`) below `#pt-summary`, removing the muted Pain Management placeholder card from `comingSoonCards.jte` while keeping **Symptom & Pain Mapper** muted.

#### Scenario: Patient home renders live Pain Management summary slot alongside Symptom Mapper Coming Soon card
- **WHEN** an authenticated patient loads `GET /patient` or non-HTMX `GET /patient/spine-visits`
- **THEN** the page includes `#pain-management-summary` wired to `hx-get="/patient/pain-management/summary"` (`hx-trigger="load"`), omits the muted Pain Management Coming Soon card, and retains only **Symptom & Pain Mapper** as a muted Coming Soon card
