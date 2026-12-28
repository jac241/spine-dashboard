# Spec Delta

## MODIFIED Requirements

### Requirement: Mobile-First Patient Shell and Demo Care-Phase Switcher
The patient portal SHALL use a dedicated mobile-first layout (`layout/patient.jte`, centered `max-w-md` container) anchored by a Jefferson Deep Navy sticky header branded `MyJeffersonHealth` and `Spine Care` (without mentioning "Surgery"), leaving `layout/main.jte` intact for login, Surgeon, and Navigator views. The header SHALL display a sync pill (`MyChart Synced` for Epic sessions, `Demo Mode` for demo persona sessions), an explicit in-app HTMX Refresh button targeting `#spine-visits`, and a CSRF-protected Sign Out action (`POST /logout`). When `spine.ui.demo-phase-switcher-enabled` is `true` (defaulting to `${spine.demo.enabled:true}` in both `dev` and `prod`, and still independently overridable via `SPINE_UI_DEMO_PHASE_SWITCHER_ENABLED`), the header SHALL display a clearly labeled 3-tab Demo Preview switcher (`Demo Mode · Preview Care Phases`) with `Outpatient` active and `Pre-Op` and `Post-Op` disabled and badged `Soon` (no Surgery tab). Rendered pages SHALL contain zero external CDN URLs, comply with strict CSP (no inline `<script>` or `onclick` handlers), and resolve static assets via `PageContext.assets().url(...)`.

#### Scenario: Patient shell uses Spine Care branding, sync pill, refresh, and CSP-safe assets
- **WHEN** an authenticated `ROLE_PATIENT` user loads `GET /patient`
- **THEN** the response renders `layout/patient.jte` branded `MyJeffersonHealth` / `Spine Care` without the word "Surgery" in the header, includes a sync pill matching the session origin (`MyChart Synced` or `Demo Mode`), includes an explicit in-app HTMX Refresh button targeting `#spine-visits`, includes a CSRF-protected `POST /logout` form, uses only app-served fingerprinted or dev static assets, and contains no inline scripts or event handlers

#### Scenario: Demo Preview phase switcher follows spine.demo.enabled by default and remains overridable
- **WHEN** `GET /patient` is rendered under `dev` or `prod` with default configuration (`spine.demo.enabled=true`) or `spine.ui.demo-phase-switcher-enabled=true`
- **THEN** the header displays the clearly labeled Demo Preview switcher with 3 tabs (`Outpatient` active, `Pre-Op` disabled with `Soon`, `Post-Op` disabled with `Soon`, and no `Surgery` tab)
- **WHEN** `GET /patient` is rendered with `spine.demo.enabled=false` (or `spine.ui.demo-phase-switcher-enabled=false`)
- **THEN** the Demo Preview switcher is omitted from the rendered HTML

### Requirement: Concurrent Live Epic FHIR R4 Outpatient Read Strategy
All outbound outpatient FHIR reads SHALL route through `FhirOutpatientGateway` (never directly from controllers). `FhirOutpatientGateway` SHALL expose five focused single-resource/search operations (`fetchAppointments`, `fetchPractitioner`, `fetchPractitionerRoles`, `fetchLocation`, `fetchActiveReferrals`). `EpicFhirOutpatientGateway` SHALL always be registered (regardless of `spine.demo.enabled`), and `MockFhirOutpatientGateway` SHALL be registered when `spine.demo.enabled` is `true`. `OutpatientCareService` SHALL select the gateway per request using an explicit `FhirDataSource` (`EPIC` for `principal.isEpicAuthenticated()`, `DEMO` otherwise) and pass the resolved gateway explicitly into JDK 27 `StructuredTaskScope` virtual threads. For `EPIC` requests, `EpicFhirOutpatientGateway` SHALL construct lightweight per-call `IGenericClient` instances bound to the user's bearer token, extract bundle resources via `BundleUtil.toListOfResourcesOfType(...)` (safely ignoring Epic `OperationOutcome` entries inside search `Bundle`s), map HTTP `404` on single-resource reads (`Practitioner`, `Location`) to `Optional.empty()`, and map HTTP `401` to `FhirUnauthorizedException`. `OutpatientCareService` SHALL orchestrate the three concurrent stages using JDK 27 `StructuredTaskScope` (JEP 533) with scoped timeouts (`fhirProperties.socketTimeout()`) and `Joiner.awaitAllSuccessfulOrThrow(...)` (cancelling in-flight sibling subtasks on any failure, propagating `FhirUnauthorizedException` directly on HTTP `401`, and mapping other failures or timeouts to `OutpatientDataUnavailableException`):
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
- **THEN** `EpicFhirOutpatientGateway` safely ignores `OperationOutcome` entries and maps `404` single-resource reads to `Optional.empty()` so `OutpatientCareService` completes the outpatient view (falling back to `participant.actor.display` for missing practitioner names)
- **WHEN** any concurrent stage sub-call fails with a non-`401` error (such as HTTP `500`/`503`) or times out
- **THEN** `Joiner.awaitAllSuccessfulOrThrow(...)` cancels in-flight siblings and throws `OutpatientDataUnavailableException`, rendering the calm inline `Try Again` banner

#### Scenario: HTTP 401 in any sub-call cancels siblings immediately and invalidates session
- **WHEN** any concurrent sub-call (`Practitioner`, `PractitionerRole`, `Location`, `ServiceRequest`, or `surgery` search) returns HTTP `401`
- **THEN** the `StructuredTaskScope` `Joiner` cancels in-flight sibling subtasks immediately and throws `FhirUnauthorizedException` directly to invalidate the user's session

#### Scenario: Explicit FhirDataSource routes Epic and Demo requests independently on one server
- **WHEN** `OutpatientCareService` is invoked with `FhirDataSource.EPIC` vs. `FhirDataSource.DEMO` on the same server instance
- **THEN** `EPIC` executes all 3 stages against `EpicFhirOutpatientGateway` and `DEMO` executes all 3 stages against `MockFhirOutpatientGateway` without relying on thread-local state or magic token strings

### Requirement: Spine Visits Card, Referral Fallback, PreCheck-In, Coming Soon Roadmap, and Mock Fixtures
For scheduled patients, the **Spine Visits** section SHALL list every upcoming matched visit chronologically with date/time, clinician name and role/specialty (supporting surgeons, PAs, and NPs), clinic name and plain-text street address (when physical), visit type/reason, `"Open in Maps"` (`https://maps.google.com/?q=...` with `target="_blank" rel="noopener noreferrer"`) when a physical street address exists, and `MyChart PreCheck-In` on `booked` visits (rendering calm non-link text *"PreCheck-In available in MyChart"* when `spine.mychart.portal-url` is blank, rendering an external link when configured, and hiding it when `status` is `arrived` or `checked-in`). When zero upcoming Spine Visits exist and one or more active matching spine referrals exist, it SHALL display the most recently authored referral (`authoredOn` descending) with referring clinician, target clinic/provider, and a `"Call to Schedule"` `tel:` button displaying the plain-text phone number (location/clinic phone or configurable `spine.outpatient.scheduling-phone`, defaulting to `1-800-JEFF-NOW` / `18005333669`). When neither visits nor referrals exist, it SHALL render a calm empty state with the configurable `"Call to Schedule"` CTA. Below Spine Visits, the view SHALL render muted **Coming Soon** placeholder cards for **Physical Therapy**, **Pain Management**, and **Symptom & Pain Mapper** containing brief descriptions and zero fake clinical data. For demo persona sessions (when `spine.demo.enabled=true` in either `dev` or `prod`), `Elena Vance` SHALL return 2 upcoming Spine Visits (`Dr. Marcus Thorne, MD` with a physical clinic address and a Spine PA-C follow-up), and `Jordan Ellis` SHALL return zero upcoming Spine Visits plus an active unscheduled spine referral.

#### Scenario: Scheduled Spine Visits card shows MD and PA visits with PreCheck-In default text
- **WHEN** `Elena Vance` loads `/patient/spine-visits` via a demo persona session with `spine.mychart.portal-url` blank
- **THEN** the Spine Visits section renders 2 chronological visits (`Dr. Marcus Thorne, MD` and a Spine PA-C visit), includes plain-text street address and `"Open in Maps"` for the in-person visit, renders `"PreCheck-In available in MyChart"` as non-link text on `booked` visits, and the shell displays muted `"Coming Soon"` cards for Physical Therapy, Pain Management, and Symptom & Pain Mapper

#### Scenario: Unscheduled referral card displays most recent referral and Call to Schedule CTA
- **WHEN** `Jordan Ellis` loads `/patient/spine-visits` via a demo persona session (or a patient has multiple active matching spine referrals and no upcoming Spine Visits)
- **THEN** the Spine Visits section displays the most recently authored active referral with referring clinician, target clinic/provider, and a `"Call to Schedule"` `tel:` link showing the plain-text phone number

#### Scenario: Empty state still gives patients a scheduling phone CTA
- **WHEN** a patient has zero upcoming Spine Visits and zero active matching spine referrals
- **THEN** the Spine Visits section displays a calm empty state with the configurable `"Call to Schedule"` `tel:` link and plain-text phone number

#### Scenario: Configured MyChart portal URL turns PreCheck-In into an external link only for booked visits
- **WHEN** `spine.mychart.portal-url` is configured and a Spine Visit has status `booked`
- **THEN** PreCheck-In renders as an external link (`target="_blank" rel="noopener noreferrer"`) to the configured URL
- **WHEN** a Spine Visit has status `arrived` or `checked-in`
- **THEN** PreCheck-In is hidden
