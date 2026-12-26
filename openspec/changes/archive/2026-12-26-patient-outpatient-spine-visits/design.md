# Design

## Context

See [proposal.md](proposal.md) for motivation and scope. Existing repo assets include the archived foundation/auth implementation (`openspec/specs/authentication-and-rbac/spec.md`, `openspec/specs/project-bootstrap/spec.md`, `openspec/specs/identity-and-audit-schema/spec.md`), the Jefferson Health / Epic FHIR R4 audit (`FEASIBILITY_AND_ARCHITECTURE.md`), design tokens (`DESIGN.md`, `tailwind.config.js`), and the outpatient mockups (`screens/patient-outpatient/OutpatientSpineView.html`, `screens/patient-outpatient-unscheduled/OutpatientUnscheduledView.html`).

Requirements are specified in:
- [specs/project-bootstrap/spec.md](specs/project-bootstrap/spec.md)
- [specs/patient-outpatient-view/spec.md](specs/patient-outpatient-view/spec.md)
- [specs/authentication-and-rbac/spec.md](specs/authentication-and-rbac/spec.md)

## Goals / Non-Goals

**Goals:**
- Deliver a mobile-first Patient Outpatient Spine Care experience engineered for MyChart WebView constraints (no browser chrome/refresh/back button, instant shell + skeleton, explicit in-app HTMX refresh and retry, plain-text addresses/phones, safe PreCheck-In defaults).
- Upgrade the build/runtime baseline to Java 27 with `--enable-preview` so `OutpatientCareService` can orchestrate the 3-stage live Epic FHIR R4 fan-out via JEP 533 `StructuredTaskScope` (fail-fast `401` sibling cancellation, scoped timeouts, and a zero-API-change path to JDK 28 JEP 543 final).
- Keep `FhirOutpatientGateway` strictly infrastructure-focused (5 single-resource/search methods with zero dependency on `SpineVisitClassifier`) while `OutpatientCareService` owns concurrency, partial-failure policy, classification, windowing, telehealth handling, and view models.
- Exercise live Epic FHIR R4 reads across `Appointment` (`appointment` and `surgery`), `Practitioner`, `PractitionerRole`, `Location`, and `ServiceRequest` with per-request deduplication.
- Keep patient-facing copy calm and empathetic — never mentioning "surgery" unless a spine surgery is actually scheduled.
- Provide clean configurable classification rules with higher-precedence PT/Pain exclusions so both real Epic production clinics and Epic Sandbox test patients can be configured without modifying code.
- Keep offline `dev,mock` demos rich with two distinct patient personas (`Elena Vance` scheduled MD + PA visits, `Jordan Ellis` unscheduled referral).

**Non-Goals:**
- Runtime demo toggle switching between live Epic Sandbox FHIR results and synthetic mock results — deferred until after real Epic Sandbox payloads are observed (the `FhirOutpatientGateway` interface cleanly supports adding a routing/toggle implementation later).
- Reading or displaying `Condition` (problem list / encounter diagnosis) summaries — deferred; `patient/Condition.read` stays out of `EpicOAuth2Config.PHASE_1_READ_ONLY_SCOPES`.
- Adding clinical PostgreSQL tables or page-view rows in `audit_events` (only Spring Session JDBC session tables `SPRING_SESSION` / `SPRING_SESSION_ATTRIBUTES` are added in `V2`).
- In-memory caching of FHIR `Location` or `PractitionerRole` resources (stateless per-request deduplication only in Phase 1).
- Building interactive Physical Therapy, Pain Management, Symptom & Pain Mapper, Pre-Op, or Post-Op screens.

## Architecture & Package Structure

Base package: `edu.jefferson.spine`

```text
pom.xml                                    (mod: java.version=27 + --enable-preview on 4 plugins)
.run/
+-- SpineDashboard (dev,epic).run.xml      (mod: add VM_PARAMETERS="--enable-preview")
+-- SpineDashboard (dev,mock).run.xml      (mod: add VM_PARAMETERS="--enable-preview")

src/main/java/edu/jefferson/spine/
+-- config/
|   +-- ClockConfig.java                   (new: Clock.systemUTC() bean for deterministic tests)
|   +-- EpicOAuth2Config.java              (mod: add Location, Practitioner, PractitionerRole scopes)
|   +-- OutpatientProperties.java          (new: @ConfigurationProperties("spine.outpatient"))
|   +-- UiProperties.java                  (new: @ConfigurationProperties("spine.ui"))
|   +-- MyChartProperties.java             (new: @ConfigurationProperties("spine.mychart"))
+-- fhir/
|   +-- FhirOutpatientGateway.java         (new: 5 focused single-resource/search methods)
|   +-- EpicFhirOutpatientGateway.java     (new: @Profile("!mock") per-call IGenericClient)
|   +-- MockFhirOutpatientGateway.java     (new: @Profile("dev & mock") Elena + Jordan fixtures)
|   +-- MockFhirPatientGateway.java        (mod: add Jordan Ellis identity constants/profile)
|   +-- FhirAppointmentSummary.java        (new: immutable record)
|   +-- FhirPractitionerDetails.java       (new: immutable record)
|   +-- FhirPractitionerRoleDetails.java   (new: immutable record)
|   +-- FhirLocationDetails.java           (new: immutable record)
|   +-- FhirReferralSummary.java           (new: immutable record)
+-- outpatient/
|   +-- package-info.java                  (new: @NullMarked)
|   +-- SpineVisitClassifier.java          (new: OR-match + higher-precedence exclusion rules)
|   +-- OutpatientCareService.java         (new: 3-stage StructuredTaskScope fan-out, window, tz,
|   |                                            telehealth, status/cards, 401-cancelling Joiner)
|   +-- OutpatientStatus.java              (new: enum SURGERY_SCHEDULED, VISIT_SCHEDULED,
|   |                                            READY_TO_SCHEDULE, OUTPATIENT_CARE)
|   +-- OutpatientDashboardView.java       (new: immutable view-model record)
|   +-- StatusBannerView.java              (new: immutable view-model record)
|   +-- SpineVisitCardView.java            (new: immutable view-model record)
|   +-- UnscheduledReferralView.java       (new: immutable view-model record)
+-- security/
|   +-- DevPersonaAuthController.java      (mod: add patient-unscheduled persona under dev,mock)
+-- web/
    +-- PatientHomeController.java         (mod: GET /patient shell only)
    +-- PatientSpineVisitsController.java  (new: GET /patient/spine-visits HTMX fragment + full page)

src/main/jte/
+-- layout/patient.jte                     (new: mobile-first nav/header, sync pill, refresh, demo tabs)
+-- patient/index.jte                      (mod: loading banner, #spine-visits skeleton, Coming Soon)
+-- patient/components/statusBanner.jte    (new: reusable banner with conditional hx-swap-oob="true")
+-- patient/components/comingSoonCards.jte (new: muted static roadmap placeholder cards)
+-- patient/spineVisits/list.jte           (new: Spine Visits/referral/empty cards + inline retry banner)
+-- patient/spineVisits/fragment.jte       (new: OOB banner + Spine Visits list for HX-Request: true)
+-- patient/spineVisits/index.jte          (new: full-page progressive enhancement inside layout/patient.jte)
+-- devLogin.jte                           (mod: add Jordan Ellis persona button under mockPatientEnabled)
```

### Flow 1: MyChart WebView Shell & 3-Stage StructuredTaskScope Read Pipeline

```text
WebView / Browser  PatientHome / SpineVisits    OutpatientCareService            FhirOutpatientGateway / Epic R4
       |                       |                            |                                      |
       | GET /patient          |                            |                                      |
       |---------------------->| Render layout/patient.jte  |                                      |
       | 200 HTML (shell+skel) | + banner + #spine-visits   |                                      |
       |<----------------------|   + static Coming Soon     |                                      |
       |                       |                            |                                      |
       | HX GET /patient/      |                            |                                      |
       |   spine-visits        | Resolve SpineUserPrincipal |                                      |
       |---------------------->| Load OAuth2 bearer token   |                                      |
       |                       | (missing -> 401 handler)   |                                      |
       |                       |--------------------------->| [Stage 1: StructuredTaskScope]       |
       |                       |                            |--> fetchAppointments("appointment") >|
       |                       |                            |--> fetchAppointments("surgery") ---->|
       |                       |                            |    (cancel siblings on HTTP 401)     |
       |                       |                            |                                      |
       |                       |                            | [Deduplicate unique PractitionerIDs] |
       |                       |                            | [Stage 2: StructuredTaskScope]       |
       |                       |                            |--> fetchPractitioner(id) ----------->|
       |                       |                            |--> fetchPractitionerRoles(id) ------>|
       |                       |                            |                                      |
       |                       |                            | [SpineVisitClassifier + Clock window]|
       |                       |                            | [Stage 3: StructuredTaskScope]       |
       |                       |                            |  If >= 1 matched Spine Visit:        |
       |                       |                            |--> fetchLocation(matchedLocId) ----->|
       |                       |                            |  Else (0 matched Spine Visits):      |
       |                       |                            |--> fetchActiveReferrals(patientId) ->|
       |                       |   OutpatientDashboardView  |                                      |
       | 200 HTML frag + OOB   |<---------------------------|                                      |
       |<----------------------| (non-HX -> full page)      |                                      |
       |                       | (401 -> HX-Redirect)       |                                      |
       |                       | (non-401 -> retry banner)  |                                      |
```

### Flow 2: Classification & Surgery-Free Status Decision Tree

```text
Incoming Appointment / Surgery / Referral
  |
  v
Matches ANY exclusion rule?
  (e.g., Physical Therapy, PT, Occupational Therapy, Pain Management, Pain Center, Anesthesiology)
  |-- YES --> EXCLUDED (never shown in Spine Visits or spine surgery status)
  |-- NO  --> Matches ANY spine inclusion rule?
                (location/dept name or ID, PractitionerRole.specialty, Appointment.specialty,
                 serviceType, practitioner ID/name, ServiceRequest code/category/performer)
                |-- NO  --> IGNORED
                |-- YES --> MATCHED

Status Banner Precedence (using MATCHED items only):
  1. Matched upcoming spine surgery exists?
       --> SURGERY_SCHEDULED  ("Your spine surgery is scheduled for <date>.")
  2. Else >= 1 upcoming Spine Visit within window (end or start+60m > now)?
       --> VISIT_SCHEDULED    ("Your next spine visit is on <date>." / count when >1)
  3. Else >= 1 active matched spine referral (newest authoredOn)?
       --> READY_TO_SCHEDULE  ("You have an active spine referral. Call to schedule your visit.")
  4. Else
       --> OUTPATIENT_CARE    ("You have no upcoming spine visits scheduled.")
```

## Decisions

1. **Instant Shell + RESTful HTMX Resource (`GET /patient` -> `GET /patient/spine-visits`)**
   - *Rationale:* Inside a MyChart mobile WebView, users lack browser Refresh/Back buttons and URL bars, and a 2-4 second blank wait while Epic responds feels broken. Rendering `layout/patient.jte` with `#patient-status-banner`, the static Coming Soon roadmap cards, and an accessible `#spine-visits` skeleton immediately keeps the UI responsive and prevents layout jump. Serving the resource at `GET /patient/spine-visits` (`PatientSpineVisitsController#index`) returns the fragment plus an out-of-band `hx-swap-oob="true"` `#patient-status-banner` for `HX-Request: true` calls (avoiding a second Epic round-trip) and a full progressively enhanced page inside `layout/patient.jte` for direct or `<noscript>` requests.

2. **Java 27 + `--enable-preview` (JEP 533 `StructuredTaskScope`) & 5-Method `FhirOutpatientGateway` Separation**
   - *Rationale:* Putting the 5 single-resource/search operations on `FhirOutpatientGateway` (`fetchAppointments`, `fetchPractitioner`, `fetchPractitionerRoles`, `fetchLocation`, `fetchActiveReferrals`) keeps `edu.jefferson.spine.fhir` pure infrastructure with zero dependency on `SpineVisitClassifier`. Each call in `EpicFhirOutpatientGateway` constructs a lightweight per-call `IGenericClient` (thread-safe across subtasks), extracts bundle entries with `BundleUtil.toListOfResourcesOfType(...)` (ignoring Epic `OperationOutcome` warnings), maps HTTP `404` on single-resource reads (`Practitioner`, `Location`) to `Optional.empty()`, maps HTTP `401` to `FhirUnauthorizedException`, and logs only structural counts/HTTP codes (never PHI or bearer tokens).
   - *3-stage orchestration in `OutpatientCareService`:* Uses `StructuredTaskScope.open(cancelOnUnauthorizedJoiner(), cfg -> cfg.withTimeout(fhirProperties.socketTimeout()))` with exception type parameter `R_X = FhirUnauthorizedException` (added in JDK 27 JEP 533). Any subtask throwing `FhirUnauthorizedException` causes the `Joiner` to immediately cancel in-flight sibling HTTP calls and throw `FhirUnauthorizedException` directly from `join()`, while non-`401` partial failures stay contained so remaining tasks complete and degrade gracefully. Patient ID and bearer token are passed explicitly into forked tasks (no reliance on `SecurityContextHolder` inside child virtual threads).
   - *Toolchain wiring:* Pass `--enable-preview` consistently across all 4 Maven plugins (`maven-compiler-plugin`, `maven-surefire-plugin`, `maven-javadoc-plugin`, and `spring-boot-maven-plugin`) and add `<option name="VM_PARAMETERS" value="--enable-preview" />` to `.run/SpineDashboard (dev,epic).run.xml` and `.run/SpineDashboard (dev,mock).run.xml`. Because JDK 28 (JEP 543) finalizes this exact API without further signature changes, migrating later only removes `--enable-preview`.

3. **Call Both `Practitioner.Read` and `PractitionerRole.Search` in Phase 1**
   - *Rationale:* Although `Appointment.participant[Practitioner].actor.display` often contains a display name, querying both `GET /Practitioner/{id}` and `GET /PractitionerRole?practitioner={id}` (deduplicated per unique provider ID) lets us inspect actual Epic Sandbox response shapes before deciding whether to optimize away `Practitioner.Read` later. `Location.Read` remains strictly scoped to matched Spine Visits.

4. **Configurable OR-Match + Higher-Precedence Exclusion Rules**
   - *Rationale:* Real patient charts mix Spine Clinic, Physical Therapy (e.g., Moss-Magee Spine PT), Pain Management, PCP, and unrelated surgeries. Exclusions always win over inclusions so PT/Pain visits or cataract surgeries never leak into Spine Visits or trigger surgery messaging.
   - *Configuration properties (`spine.outpatient.*`, `spine.ui.*`, `spine.mychart.*`):*

     | Property | Default | Purpose |
     |---|---|---|
     | `spine.outpatient.clinic-timezone` | `America/New_York` | Formatting & `{today}` query date |
     | `spine.outpatient.scheduling-phone` | `1-800-JEFF-NOW` | Plain-text CTA label fallback |
     | `spine.outpatient.scheduling-phone-href` | `18005333669` | `tel:` href fallback |
     | `spine.outpatient.classification.department-names` | `Spine,Neurosurgery,Orthopedic Spine` | OR-match substring list on Location/dept name |
     | `spine.outpatient.classification.location-ids` | *(empty)* | OR-match exact FHIR `Location.id` list |
     | `spine.outpatient.classification.specialties` | `Spine,Neurosurgery,Spinal` | OR-match on `PractitionerRole` / `Appointment.specialty` |
     | `spine.outpatient.classification.service-types` | `Spine` | OR-match on `Appointment.serviceType` |
     | `spine.outpatient.classification.practitioner-ids` | *(empty)* | OR-match exact FHIR `Practitioner.id` list (handy for Sandbox) |
     | `spine.outpatient.classification.practitioner-names` | *(empty)* | OR-match substring list on practitioner display name |
     | `spine.outpatient.classification.referral-keywords` | `Spine,Neurosurgery,Lumbar,Cervical,Thoracic,Radiculopathy` | OR-match on `ServiceRequest` code/category/performer |
     | `spine.outpatient.classification.exclusions` | `Physical Therapy,PT,Occupational Therapy,Pain Management,Pain Center,Anesthesiology` | Higher-precedence exclusion list (applied to all 3 types) |
     | `spine.outpatient.classification.telehealth-keywords` | `Telehealth,Video,Virtual,Telemedicine` | Telehealth detection on appointment/location |
     | `spine.ui.demo-phase-switcher-enabled` | `true` (`dev`), `false` (`prod`) | Controls 3-tab Demo Preview switcher |
     | `spine.mychart.portal-url` | *(blank)* | External PreCheck-In link when set; text hint when blank |

5. **Pure Scheduling Status Banner & No Premature Surgery Language**
   - *Rationale:* Back-pain patients should never see the word "surgery" unless a spine surgery is actually scheduled. Deferring `Condition` avoids stale/unrelated problem-list noise and lets us keep `patient/Condition.read` out of runtime OAuth scopes until a later change needs it.

6. **WebView-Safe External Links & Default PreCheck-In Hint**
   - *Rationale:* Mobile MyChart WebViews can double-prompt login if an external URL redirects back to MyChart web, and some WebViews restrict `target="_blank"`. Always displaying plain-text street addresses and phone numbers alongside `Open in Maps` / `tel:` keeps critical info accessible, and defaulting `spine.mychart.portal-url` to blank renders a calm non-link hint (*"PreCheck-In available in MyChart"*).

7. **Injected `Clock` Bean**
   - *Rationale:* Makes the same-day cutoff rule (`end`, or `start + 60m` when absent) and Eastern Time DST formatting 100% deterministic in unit tests.

8. **Gateway Boundary Ready for Future Epic-vs-Mock Toggle**
   - *Rationale:* Keeping all outpatient reads behind `FhirOutpatientGateway` allows a future change to add a session-scoped toggle between live Epic Sandbox results and synthetic mock results once we inspect real sandbox data, without polluting this slice with speculative toggle state.

## Risks / Trade-offs

- **[Risk] Public Epic Sandbox test patients lack Spine departments or `ServiceRequest` referrals** -> *Mitigation:* Use explicit `spine.outpatient.classification.*` overrides (e.g., `practitioner-ids` or `department-names`) in `.env` / `application-dev.properties` during sandbox testing without introducing a blind match-all switch, and keep `dev,mock` (`Elena Vance` + `Jordan Ellis`) for offline demos.
- **[Risk] `--enable-preview` compatibility with Error Prone `2.54.0`, NullAway `0.14.4`, Spotless `3.11.0`, and `maven-javadoc-plugin` on JDK 27** -> *Mitigation:* Execute and verify the Java 27 + `--enable-preview` toolchain upgrade first (Task 1.1) before implementing new feature code so any parser/doclint flag quirk is caught immediately.
- **[Risk] JDK 27 non-LTS release and preview bytecode version lock** -> *Mitigation:* Localize `StructuredTaskScope` usage inside `OutpatientCareService` behind `FhirOutpatientGateway`; note that JDK 28 JEP 543 finalizes the exact same API so moving off preview later only removes `--enable-preview`.
- **[Risk] `StructuredTaskScope` `CancelledByTimeoutException` handling** -> *Mitigation:* Use `Joiner.awaitAllSuccessfulOrThrow(...)` uniformly across all stages so `FhirUnauthorizedException` always propagates directly to invalidate the session, while all other failures and timeouts map to `OutpatientDataUnavailableException` (rendering the calm inline `Try Again` banner). Single-resource `404`s still map to `Optional.empty()` in `EpicFhirOutpatientGateway`.
- **[Risk] `PractitionerRole.Search` returns multiple roles/specialties for a provider** -> *Mitigation:* Collect all specialty displays/codes across returned `PractitionerRole` entries for classification matching, and select the most relevant spine-matching role label (or first non-blank specialty/code) for display.
- **[Risk] Short exclusion tokens like `"PT"` causing substring false positives (e.g., `"Optometry"` or `"Script"` or `"Department"`)** -> *Mitigation:* Match short tokens (<= 3 chars, such as `PT`) on **word boundaries** (`\bPT\b`, case-insensitive) rather than naive substring `contains`, while longer phrases match case-insensitively.
- **[Risk] MyChart WebView blocking `target="_blank"` on Maps/PreCheck-In** -> *Mitigation:* Plain-text clinic address and phone number are always visible directly on the card, and `spine.mychart.portal-url` defaults to blank calm text.
- **[Risk] `DevMockProfileTest` form count changes with the 4th persona** -> *Mitigation:* Update the test assertion from 3 to 4 forms on `/dev/login` and verify `Elena Vance` and `Jordan Ellis` persist separate `patients` rows.

## Epic FHIR R4 Sandbox Setup & Rollback Notes

- **Epic Sandbox App Registration (`fhir.epic.com`)**: Ensure `Location.Read (R4)`, `Practitioner.Read (R4)`, and `PractitionerRole.Search (R4)` are selected alongside the existing Phase 1 APIs. (`Condition.Read` may remain checked in the portal even though runtime scopes omit it until needed.)
- **Session Persistence & Token Storage**: `spring-boot-starter-session-jdbc` with Flyway `V2__create_spring_session.sql` (`spring.session.jdbc.initialize-schema=never`), `SessionConfig` (`DefaultCookieSerializer` binding `server.servlet.session.cookie.*` alongside explicit `spring.session.timeout`), `Serializable` `SpineUserPrincipal`, and `HttpSessionOAuth2AuthorizedClientRepository` so both `dev` (DevTools restarts for `dev,mock` and `dev,epic`) and `prod` (multi-replica rolling deploys, automatic idle-timeout eviction of abandoned WebView tokens) share identical PostgreSQL-backed session storage.
- **Rollback**: Reverting this change only requires dropping `SPRING_SESSION_ATTRIBUTES` / `SPRING_SESSION` (or keeping them unused) and reverting code/config changes; `V1` tables (`patients`, `audit_events`) are untouched.
