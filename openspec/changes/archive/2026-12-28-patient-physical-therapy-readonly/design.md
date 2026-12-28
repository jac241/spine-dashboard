# Design

## Context

See [proposal.md](proposal.md) for motivation and scope. Current state relevant to design:

- `GET /patient` renders `layout/patient.jte` immediately with zero outbound FHIR calls, loading `#spine-visits` via HTMX (`GET /patient/spine-visits`), followed by muted **Coming Soon** cards (`patient/components/comingSoonCards.jte`) for Physical Therapy, Pain Management, and Symptom & Pain Mapper.
- `OutpatientCareService` uses a single `FhirOutpatientGateway` (`HapiFhirOutpatientGateway`) routed per call via `FhirCallContext` (`EPIC` -> `spine.fhir.base-url` + bearer token; `DEMO` -> `spine.demo.fhir-base-url` with zero `Authorization` header) across three JDK 27 `StructuredTaskScope` (JEP 533) stages.
- `EpicOAuth2Config.PHASE_1_READ_ONLY_SCOPES` already authorizes `patient/Appointment.read`, `patient/Practitioner.read`, `patient/PractitionerRole.read`, `patient/Location.read`, and `patient/ServiceRequest.read`; `patient/Encounter.read` is not requested.
- `SpineVisitClassifier` excludes `Physical Therapy`, `PT`, `Occupational Therapy`, `Pain Management`, `Pain Center`, and `Anesthesiology` with higher precedence over inclusions.
- `src/main/jte/patient/spineVisits/list.jte` contains the only 3 `font-mono` usages in live JTE templates (lines 50, 67, and 137).
- `DemoFhirSeedBundleBuilder` seeds 3 synthetic patient charts (`Elena Vance`, `Jordan Ellis`, `Robert Chen`) into the loopback HAPI FHIR R4 JPA sidecar (`127.0.0.1:8088/fhir`).
- Strict CSP (`script-src 'self'`, no inline `<script>` or `onclick`/`oninput` handlers) is enforced globally, and `ArchitectureRulesTest` enforces `@NullMarked` on every package under `edu.jefferson.spine`, exclusive use of `org.jspecify.annotations.Nullable`, no direct `IGenericClient` usage in controllers, and no client-supplied `patientId` parameters in `/patient/**` controllers.

## Goals / Non-Goals

**Goals:**
- Deliver read-only Physical Therapy with zero new Epic OAuth2 scopes, zero Flyway/PostgreSQL migrations, and zero duplicated token-resolution or FHIR-client code.
- Preserve instant first paint on both `/patient` and `/patient/physical-therapy/sessions` for MyChart mobile WebViews.
- Follow Rails-style singular/collection REST routing with stateless completed-session pagination.
- Keep preview write/relief controls visible and disabled without inventing fake clinical percentages or ratings.
- Support all four PT states (`UPCOMING_AND_COMPLETED`, `UPCOMING_ONLY`, `REFERRAL_ACTIVE`, `NO_RECORDS`) and multi-page pagination directly in Demo Mode via expanded `Elena Vance` fixtures and a new 4th patient persona (`Maya Brooks`).
- Align Outpatient and PT typography to `font-label` + `tabular-nums` matching the updated Stitch mockups.

**Non-Goals:**
- Manual outside-clinic PT session creation/editing, clinic location autocomplete, relief percentage storage, or Flyway migrations (deferred to a follow-up change).
- Requesting `patient/Encounter.read` or querying `Procedure` for PT history.
- Changing `tailwind.config.js`, `DESIGN.md`, `FEASIBILITY_AND_ARCHITECTURE.md`, `screens/**`, or `layout/main.jte`.

## Decisions

### 1. `/patient` PT Summary Fetching: Independent Parallel HTMX Slot (Option A)
- **Decision:** Keep `GET /patient` zero-FHIR and render two independent parallel HTMX slots: `#spine-visits` (`hx-get="/patient/spine-visits"`) and `#pt-summary` (`hx-get="/patient/physical-therapy/summary"`). Both fire purely on `hx-trigger="load"` (no header Refresh button).
- **Alternatives considered:**
  - *Option B (piggyback on `/patient/spine-visits` via `hx-swap-oob="#pt-summary"`)*: Rejected because widening `Spine Visits`'s Stage 1 query to `date=ge{today - 180d}` + `fulfilled` slows down Spine Visits with 180 days of all-specialty appointments and couples Spine Visits error states to PT enrichment.
  - *Option C (emit latest PT appointment ID from Spine Visits and fetch by ID)*: Rejected because it breaks for unscheduled/referral-only patients (`Jordan Ellis`), creates a serial request waterfall, still requires search calls for visit counts and referrals, and forces ownership validation on a client-supplied appointment ID.

### 2. Rails-Style Singular & Collection REST Endpoints with Content Negotiation
- **Decision:**
  - `GET /patient/physical-therapy/summary` (`PatientPhysicalTherapySummaryController#show`, singular resource): returns the `#pt-summary` HTML fragment for `HX-Request: true`, or `302` redirects to `/patient` for direct non-HTMX browser visits.
  - `GET /patient/physical-therapy/sessions` (`PatientPhysicalTherapySessionsController#index`, collection resource):
    - Without `HX-Request: true`: returns the instant mobile shell (`patient/physicalTherapy/shell.jte`) with contextual sub-page header and an accessible loading skeleton carrying `hx-get="/patient/physical-therapy/sessions"` and `hx-trigger="load"` (plus a calm `<noscript>` fallback note — no outbound FHIR calls during shell render).
    - With `HX-Request: true` and no `completed=true`: runs the 3-stage PT pipeline and returns the full PT content fragment (`patient/physicalTherapy/fragment.jte`: summary card, disabled `Log PT Session` form, Upcoming PT Visits, first page of Completed Sessions + `"Show More"`, or referral/empty state).
    - With `HX-Request: true` and `completed=true` (`page` default `1`): runs the PT pipeline for the requested 5-item slice and returns only the next page of completed session cards plus the updated `"Show More"` button (or none on the final page) for `hx-swap="outerHTML"` on the `"Show More"` container (`patient/physicalTherapy/completedPage.jte`).
- **Rationale:** Matches Rails singular/collection routing conventions, avoids an extra `/patient/physical-therapy` wrapper route, keeps `/patient/physical-therapy/sessions` instant on tap in WebViews, and keeps pagination completely stateless without session/DB caching. Non-positive `page` values normalize to `1`; pages beyond the end return an empty slice with no `"Show More"` button.

### 3. Remove Header Refresh Button & Use Plain `hx-trigger="load"`
- **Decision:** Remove the header Refresh button, `#spine-visits-refresh-indicator`, and `patient.header.refresh` from `layout/patient.jte` and `messages.properties` (and drop `hx-indicator="#spine-visits-refresh-indicator"` from `patient/index.jte` and `patient/spineVisits/list.jte`). `#spine-visits`, `#pt-summary`, and `#pt-sessions` auto-load purely via `hx-trigger="load"`, leaving `src/main/resources/static/js/app.js` completely untouched.
- **Rationale:** Neither `OutpatientSpineView.html` nor `PhysicalTherapyView.html` includes a header Refresh button, this internal browser demo already supports standard browser reload and back navigation, and every inline error banner retains its own HTMX `Try Again` button. Dropping the header button eliminates custom JS events and extra indicator plumbing altogether.

### 4. Parameterized `layout/patient.jte` Contextual Sub-Page Header
- **Decision:** Extend `layout/patient.jte` with optional parameters (`boolean contextualHeader = false`, `@Nullable String backUrl = null`, `@Nullable String headerSubtitle = null`).
  - Default mode (`contextualHeader = false`): renders existing `MyJeffersonHealth` / `Spine Care` branding, sync pill, CSRF Sign Out, and optional 3-tab Demo Preview switcher (no header Refresh button).
  - Contextual mode (`contextualHeader = true`): renders `<-` back anchor to `/patient`, `Physical Therapy` title (`title`) + patient subtitle (`headerSubtitle`), sync pill, CSRF Sign Out (no header Refresh button), and omits the 3-tab Demo Preview switcher regardless of `spine.ui.demo-phase-switcher-enabled`.

### 5. FHIR R4 Query Strategy: `Appointment.Search` 180-Day Lookback (No `Encounter.read`)
- **Decision:** Keep existing `PHASE_1_READ_ONLY_SCOPES` untouched. Add an overload on `FhirOutpatientGateway`:
  ```java
  List<FhirAppointmentSummary> fetchAppointments(
          String fhirPatientId,
          FhirCallContext callContext,
          String serviceCategory,
          Collection<String> statuses,
          LocalDate fromDate);
  ```
  Existing 4-argument `fetchAppointments(..., serviceCategory, fromDate)` delegates with `List.of("booked", "arrived", "checked-in")` so `OutpatientCareService` and its existing tests remain unchanged.
- **Pipeline in `PhysicalTherapyService` (3 JDK 27 `StructuredTaskScope` stages):**
  - **Stage 1:** Fetch `Appointment?patient={id}&service-category=appointment&status=booked,arrived,checked-in,fulfilled&date=ge{today - lookbackDays}` (default `180` days in clinic timezone). Split candidate appointments into:
    - *Upcoming:* status in `booked`/`arrived`/`checked-in` and effective end (`end` or `start + 60m`) strictly after `clock.instant()`, sorted ascending by `start`.
    - *Completed:* status `fulfilled`, sorted descending by `start` (newest first). Ignore `cancelled`, `noshow`, and `entered-in-error`.
  - **Stage 2:** Deduplicate `Practitioner` IDs across candidate upcoming + completed appointments and concurrently fetch `Practitioner/{id}` and `PractitionerRole?practitioner={id}`. Apply `PtVisitClassifier` using enriched practitioner and role data.
  - **Stage 3:**
    - For `loadSummary`: fetch `Location` only for the next upcoming PT visit (if any) to show clinic name; if zero upcoming PT visits exist, fetch `ServiceRequest?patient={id}&status=active` to detect an active matching PT referral.
    - For `loadSessions` (page 1): slice completed appointments to `[0, pageSize)`, fetch `Location` only for upcoming PT visits + visible page-1 completed slice; if zero upcoming PT visits exist, also fetch `ServiceRequest?patient={id}&status=active`. Re-check `PtVisitClassifier` after `Location.name` enrichment for appointments whose location was fetched.
    - For `loadCompletedPage(page)`: slice completed appointments to `[(page-1)*pageSize, page*pageSize)` and fetch `Location` only for that slice (never fetching `ServiceRequest`).
  - **Failure handling:** Reuse the identical `StructuredTaskScope.Joiner.awaitAllSuccessfulOrThrow` mapping: `FhirUnauthorizedException` propagates immediately cancelling siblings; `IllegalStateException` propagates; other errors/timeouts wrap in `PhysicalTherapyDataUnavailableException` rendering calm inline retry banners.

### 6. Dedicated `PtVisitClassifier` and `PhysicalTherapyProperties`
- **Decision:** Introduce `PhysicalTherapyProperties` (`@ConfigurationProperties(prefix = "spine.outpatient.pt")`) bound in `application.properties`:
  - `lookback-days`: `180`
  - `completed-page-size`: `5`
  - `scheduling-phone`: `1-800-JEFF-NOW`
  - `scheduling-phone-href`: `18005333669`
  - `classification`:
    - `department-names`: `Physical Therapy,PT,Moss-Magee`
    - `location-ids`: empty
    - `specialties`: `Physical Therapy,PT`
    - `service-types`: `Physical Therapy,PT`
    - `practitioner-ids`: empty
    - `practitioner-names`: empty
    - `referral-keywords`: `Physical Therapy,PT,Moss-Magee,Physiotherapy`
    - `exclusions`: `Occupational Therapy,OT,Physical Medicine,PM&R`
    - `telehealth-keywords`: `Telehealth,Video,Virtual,Telemedicine`
- **Matching rule:** Reuse the word-boundary matching logic for short tokens (`length <= 3`, e.g., `PT`, `OT`) so `"Total"`, `"Other"`, `"Optometry"`, or `"Department"` never trigger false matches. `PM&R` contains `&`, so word-boundary matching uses `(?<![\\p{Alnum}])` / `(?![\\p{Alnum}])` which matches `PM&R` cleanly as a token. Extract the shared `TermMatcher` helper (or keep a small package-friendly utility under `edu.jefferson.spine.outpatient` or `edu.jefferson.spine.fhir`) if convenient — avoid duplicating regex compilation logic.

### 7. Shared `PatientFhirCallContextResolver`
- **Decision:** Extract `resolveEpicBearerToken` + `FhirCallContext` creation out of `PatientSpineVisitsController` into a `@Component` `PatientFhirCallContextResolver` in `edu.jefferson.spine.web`. Both `PatientSpineVisitsController` and the two PT controllers call `contextResolver.resolve(principal, authentication, request)`.
- **Rationale:** Guarantees identical Epic token expiry validation, missing-patient-ID rejection, and `FhirDataSource.EPIC` vs. `FhirDataSource.DEMO` routing across all `/patient/**` endpoints without copy-pasting ~40 lines per controller.

### 8. Disabled Preview Controls & Zero Fake Clinical Data
- **Decision:** Match the Stitch `PhysicalTherapyView.html` layout while disabling every write/rating control (`disabled` attribute, muted classes, `aria-disabled="true"` where appropriate):
  - Summary card shows `Next Visit · Scheduled` (or `Not Scheduled` badge) and `{N} Completed Visits` — omits `+35%` relief total entirely.
  - `+ Log Visit` button is `disabled` with `Coming Soon` tooltip/label.
  - `Log PT Session` card carries a `Coming Soon` pill (instead of `Epic Auto-Fill Ready`), short calm note (*"Logging outside PT sessions and relief ratings is coming soon."*), and disabled inputs with blank/empty values (no pre-filled `"Moss-Magee PT"`, `"K. Miller, DPT"`, or `"45% better"`).
  - Completed session cards (`Visit #N` down to `Visit #1`) show authentic FHIR visit type/description, clinic date/name, therapist, and `Epic Synced` pill, plus a disabled Symptom Relief row labeled `Not yet rated` / `Coming Soon` with a disabled range slider (no `value="40"` fabricated relief percentage).
  - Upcoming-only state (`Robert Chen`): **Upcoming PT Visits** shows the scheduled appointment; **Completed Sessions** shows `"No completed PT sessions yet"` (not `"No Epic PT Records Found"`).
  - Referral state (`Jordan Ellis`): shows `Ready to Schedule` badge, newest matching active PT referral, and `"Call to Schedule"` `tel:` button.
  - Zero-PT state (`Maya Brooks`): shows `Not Scheduled`, `0` visits, calm `"No Epic PT Records Found"` banner (*"Attending a non-Jefferson PT clinic? Manual logging for outside PT sessions is coming soon."*), and the disabled `Log PT Session` form.

### 9. Package & Template Blueprint
```text
src/main/java/edu/jefferson/spine/
  config/
    PhysicalTherapyProperties.java
  fhir/
    FhirOutpatientGateway.java          (add status-parameterized overload)
    HapiFhirOutpatientGateway.java      (implement overload)
    DemoPersonaFixtures.java            (add Maya Brooks + PT fixture IDs)
    DemoFhirSeedBundleBuilder.java      (Elena 2 upcoming + 12 fulfilled PT; Maya Brooks)
  pt/
    package-info.java                   (@NullMarked)
    PtStatus.java                       (UPCOMING_AND_COMPLETED, UPCOMING_ONLY, REFERRAL_ACTIVE, NO_RECORDS)
    PtVisitClassifier.java
    PhysicalTherapyService.java
    PhysicalTherapyDataUnavailableException.java
    PtSummaryView.java
    PtSessionsView.java
    PtSessionCardView.java
    PtCompletedPageView.java
    PtReferralView.java
  security/
    DemoPersonaAuthController.java      (add patient-no-pt case)
  web/
    PatientFhirCallContextResolver.java (extracted from PatientSpineVisitsController)
    PatientSpineVisitsController.java   (reuse resolver)
    PatientPhysicalTherapySummaryController.java
    PatientPhysicalTherapySessionsController.java

src/main/jte/
  layout/patient.jte                    (optional contextual header; header Refresh removed)
  demoLogin.jte                         (add Maya Brooks form button)
  patient/
    index.jte                           (add #pt-summary HTMX slot; drop hx-indicator)
    spineVisits/index.jte               (add #pt-summary HTMX slot)
    spineVisits/list.jte                (3x font-mono -> font-label tabular-nums; drop hx-indicator)
    components/comingSoonCards.jte      (keep Pain Management + Symptom Mapper only)
    physicalTherapy/
      summary.jte                       (4-state summary card linking to /sessions + retry state)
      shell.jte                         (instant contextual shell + skeleton)
      fragment.jte                      (full PT view: summary, disabled form, upcoming, completed, referral, empty)
      completedPage.jte                 (next 5 completed cards + Show More button)
      sessionCard.jte                   (reusable upcoming / completed card partial)
```

### 10. Demo Fixtures (`Elena Vance` + `Maya Brooks`)
- `Elena Vance` (`mock-elena-vance`):
  - Keep existing Spine Visits (`mock-appt-elena-md`, `mock-appt-elena-pa`), PCP, Pain, cancelled spine, and Ophthalmology surgery untouched.
  - Keep existing upcoming PT (`mock-appt-elena-pt`, +6d) and add a 2nd upcoming PT (`mock-appt-elena-pt-2`, +13d, telehealth or 2nd Moss-Magee clinic so both card variants can be verified; e.g., Moss-Magee Chestnut St in-person to showcase clinic variety).
  - Add 12 completed (`fulfilled`) Moss-Magee PT appointments (`mock-appt-elena-pt-past-01` .. `mock-appt-elena-pt-past-12`) spaced roughly twice weekly over the past ~90 days (e.g., `-4d, -8d, -12d, -16d, -21d, -25d, -30d, -35d, -42d, -49d, -56d, -63d`), well inside the 180-day lookback window and yielding 3 pages (`5 + 5 + 2`).
- `Maya Brooks` (`mock-maya-brooks` / `MRN778899`, persona `patient-no-pt`):
  - 1 upcoming Spine Visit with `Dr. Marcus Thorne, MD` (+8d), 1 excluded Primary Care appointment with `Dr. Hannah Lee, MD` (+4d), **0 PT appointments**, **0 PT referrals**, plus baseline non-PT `MedicationRequest`, `DiagnosticReport`, `Observation`, and `Procedure` entries (so charts remain realistic across all Phase 1 read-only resource types).
  - Listed on `/demo/login` as `Maya Brooks (Patient — No Epic PT Records)`.

## Risks / Trade-offs

- **Risk: Two parallel `Appointment.Search` requests on `/patient` load** -> Mitigation: Both run concurrently over HTTP/2/keep-alive, Spine Visits keeps its fast `date=ge{today}` filter, and PT isolates slowness/timeouts behind its own calm retry banner without failing Spine Visits.
- **Risk: Real Epic tenants may have >100 appointments in 180 days or paginate FHIR `Bundle`s** -> Mitigation: Current scope reads the returned `Bundle` page via `BundleUtil.toListOfResourcesOfType(...)` (matching existing `HapiFhirOutpatientGateway`); following `Bundle.link[relation=next]` can be added in a future hardening change if observed in Jefferson's live tenant.
- **Risk: Completed PT appointment `Location` reads on pagination** -> Mitigation: Stage 3 fetches `Location` strictly for the current 5-item slice (not all 12+ completed visits), keeping each `"Show More"` call bounded.
- **Risk: Re-classifying after Stage 3 `Location` reads shifts total count** -> Mitigation: Run Stage 3 `Location` fetches for the visible slice and filter strictly; note that in Epic/HAPI `Appointment.participant.actor.display` normally carries the PT department name, so Stage 2 classification is already accurate for total counts.
- **Risk: Local `AGENTS.md` modification already present in working tree** -> Mitigation: Leave unrelated working tree edits untouched; strictly obey Rails REST conventions, Javadoc provenance/`@throws`/preconditions, JSpecify `@NullMarked`, Spotless, Error Prone + NullAway, ArchUnit, and CSP rules.
- **Risk: Disabled range slider visual affordance** -> Mitigation: Use clear `disabled`, `opacity-60`, `cursor-not-allowed`, and explicit `Not yet rated · Coming Soon` text so patients never mistake disabled controls for broken inputs.
