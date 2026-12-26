# Proposal

## Why

The authenticated patient landing route (`GET /patient`) currently renders only a minimal placeholder confirming the user's display name inside the wide desktop layout shell (`layout/main.jte`). Before building interactive symptom mapping or PT/Pain tracking tables, patients need the first real outpatient experience: a mobile-first shell designed for MyChart WebView resilience, a patient-friendly status banner that avoids mentioning surgery unless a spine surgery is actually scheduled, and live **Spine Visits** (covering surgeons, PAs, and NPs) powered by Epic FHIR R4 reads alongside realistic offline `dev,mock` personas and muted Coming Soon roadmap cards. Upgrading the build/runtime baseline to Java 27 with `--enable-preview` lets our 3-stage concurrent FHIR fan-out use JEP 533 `StructuredTaskScope` (fail-fast `401` sibling cancellation, scoped timeouts, and a zero-API-change path when JDK 28 JEP 543 finalizes).

## What Changes

- **Java 27 + `--enable-preview` toolchain upgrade**: Bump `<java.version>` in `pom.xml` from `25` to `27` and pass `--enable-preview` consistently to `maven-compiler-plugin`, `maven-surefire-plugin`, `maven-javadoc-plugin`, and `spring-boot-maven-plugin`, plus `--enable-preview` VM parameters in `.run/SpineDashboard (dev,epic).run.xml` and `.run/SpineDashboard (dev,mock).run.xml`, enabling JEP 533 `StructuredTaskScope`.
- **Expanded Phase 1 read-only SMART scopes**: Add `patient/Location.read`, `patient/Practitioner.read`, and `patient/PractitionerRole.read` to `EpicOAuth2Config.PHASE_1_READ_ONLY_SCOPES`. Leave `patient/Condition.read` out of runtime scopes until a later change reads `Condition` (following HIPAA least-privilege), and continue excluding `offline_access`.
- **Narrow 5-method FHIR outpatient gateway & 3-stage `StructuredTaskScope` orchestration**: Introduce a focused 5-method `FhirOutpatientGateway` (`fetchAppointments`, `fetchPractitioner`, `fetchPractitionerRoles`, `fetchLocation`, `fetchActiveReferrals`) implemented by `EpicFhirOutpatientGateway` (`@Profile("!mock")`) and `MockFhirOutpatientGateway` (`@Profile("dev & mock")`). Orchestrate the 3 concurrent stages inside `OutpatientCareService` using JDK 27 `StructuredTaskScope` (JEP 533) with a `401`-cancelling `Joiner` (`FhirUnauthorizedException` as `R_X`) and scoped timeouts: fetch clinic appointments (`service-category=appointment`) and scheduled surgeries (`service-category=surgery`) concurrently in Stage 1, fetch **both** `GET /Practitioner/{id}` and `GET /PractitionerRole?practitioner={id}` concurrently (deduplicated per unique provider so real Epic Sandbox payloads for both resources can be inspected) in Stage 2, and in Stage 3 fetch `GET /Location/{id}` (deduplicated) only for matched Spine Visits or query `GET /ServiceRequest?patient={id}&status=active` only when zero upcoming Spine Visits match.
- **Configurable spine classification & higher-precedence PT/Pain exclusions**: Add configurable OR-match lists (`spine.outpatient.classification.*`) across location/department name or ID, `PractitionerRole.specialty`, `Appointment.specialty`, `Appointment.serviceType`, practitioner ID/name, and `ServiceRequest` `code`/`category`/`performer.display`, paired with higher-precedence exclusion rules (Physical Therapy, PT, Occupational Therapy, Pain Management, Pain Center, Anesthesiology) applied uniformly to clinic visits, scheduled surgeries, and referrals. Support explicit sandbox/demo overrides via properties or environment variables without any blind match-all switch.
- **Mobile-first patient shell & MyChart WebView UX (`layout/patient.jte`)**: Add a dedicated mobile-first centered layout branded `MyJeffersonHealth` / `Spine Care` (without mentioning "Surgery"), leaving `layout/main.jte` untouched for login, Surgeon, and Navigator views. Include a sync pill (`MyChart Synced` vs. `Demo Mode`), an explicit in-app HTMX Refresh button, CSRF-protected Sign Out, and a clearly labeled 3-tab Demo Preview switcher (`Outpatient` active, `Pre-Op` and `Post-Op` disabled/"Soon", no Surgery tab) controlled by `spine.ui.demo-phase-switcher-enabled` (`true` in `dev`, `false` in `prod`, env-overridable). Render the shell, loading status banner, Spine Visits skeleton, and static Coming Soon cards immediately on `GET /patient` and load `#spine-visits` (plus out-of-band `#patient-status-banner`) asynchronously via `hx-get="/patient/spine-visits" hx-trigger="load"` (with full-page progressive enhancement when `HX-Request` is absent), with a calm inline error banner and `Try Again` button for non-`401` outages.
- **Patient-friendly status banner & Spine Visits card**: Render a pure scheduling status banner (no `Condition`/diagnosis text; **never mentions surgery** unless a matching spine surgery is actually scheduled). List all upcoming matched Spine Visits chronologically with `America/New_York` (configurable) timezone formatting, clinician name plus role/specialty (supporting MD/DO surgeons, PAs, and NPs), always-visible plain-text clinic address and phone numbers for WebView resilience, `Open in Maps` suppressed when no physical street address exists (showing a telehealth label when detected), and `MyChart PreCheck-In` on `booked` visits (defaulting to calm non-link text unless `spine.mychart.portal-url` is explicitly configured). Provide a `Ready to Schedule` referral card (most recent matching active `ServiceRequest`) and neutral empty state, both carrying a configurable `Call to Schedule` `tel:` CTA (`1-800-JEFF-NOW` default). Add muted Coming Soon placeholder cards for Physical Therapy, Pain Management, and Symptom & Pain Mapper with zero hardcoded fake clinical data.
- **Expanded `dev,mock` personas**: Keep `Elena Vance` with 2 upcoming Spine Visits (`Dr. Marcus Thorne, MD` and a Spine PA-C follow-up covering both physical clinic address and telehealth/role labels), and add a second distinct mock patient persona (`Jordan Ellis — Unscheduled Referral`, with a separate synthetic `fhir_patient_id` and MRN) on `/dev/login` so both scheduled and unscheduled states can be demoed offline.
- **PostgreSQL-backed persistent HTTP sessions (Spring Session JDBC)**: Add `spring-boot-starter-session-jdbc` and Flyway `V2__create_spring_session.sql` (`SPRING_SESSION`, `SPRING_SESSION_ATTRIBUTES`), make `SpineUserPrincipal` `Serializable`, and switch Epic OAuth2 token storage from `InMemoryOAuth2AuthorizedClientService` to `HttpSessionOAuth2AuthorizedClientRepository`. Keeps both `dev,mock` and `dev,epic` sessions alive across Spring Boot DevTools restarts, enables multi-replica production deploys, and automatically evicts abandoned WebView sessions and tokens on the idle timeout, logout, or upstream `401`.

### Out of Scope

- Runtime demo toggle switching between live Epic Sandbox FHIR results and synthetic mock results during a demo — planned as a follow-up change after inspecting real Epic Sandbox responses (the `FhirOutpatientGateway` boundary keeps that cleanly extensible).
- `Condition` / problem-list / encounter-diagnosis clinical summary text (status-only banner for now; `patient/Condition.read` remains out of runtime scopes).
- Interactive Physical Therapy, Pain Management, Symptom & Pain Mapper, Pre-Op, Post-Op, and Day-of-Surgery views.
- New clinical PostgreSQL tables or page-view rows in `audit_events` (only Spring Session JDBC infrastructure tables `SPRING_SESSION` / `SPRING_SESSION_ATTRIBUTES` are added in `V2`).
- In-memory caching of FHIR resources (kept stateless and deduplicated per request for Phase 1).
- Clinician-side multi-patient roster or Epic Backend Services (`private_key_jwt`).

## Capabilities

### New Capabilities
- `patient-outpatient-view`: Mobile-first patient shell (`layout/patient.jte`) with MyChart WebView-ready HTMX skeleton loading and in-app refresh/retry, clearly labeled 3-tab Demo Preview switcher, concurrent live Epic FHIR R4 outpatient reads (`Appointment`, `Practitioner`, `PractitionerRole`, `Location`, `ServiceRequest`), configurable spine classification with higher-precedence PT/Pain exclusions, telehealth and clinic-timezone handling, surgery-free-unless-scheduled status banner, chronological Spine Visits card with PreCheck-In and scheduling CTAs, Coming Soon roadmap placeholders, and offline `dev,mock` outpatient fixtures.

### Modified Capabilities
- `project-bootstrap`: Upgrade Java build/runtime baseline to Java 27 with `--enable-preview` across Maven plugins and IntelliJ Spring Boot `.run/` configurations to enable JEP 533 `StructuredTaskScope`.
- `authentication-and-rbac`: Expand Phase 1 read-only SMART scopes to include `patient/Location.read`, `patient/Practitioner.read`, and `patient/PractitionerRole.read`, and expand `dev,mock` patient persona authentication to provide both `Elena Vance` (scheduled Spine Visits) and `Jordan Ellis` (unscheduled spine referral) with distinct synthetic identifiers.

## Impact

- **Existing files to modify on apply**:
  - `pom.xml`
  - `.run/SpineDashboard (dev,epic).run.xml`
  - `.run/SpineDashboard (dev,mock).run.xml`
  - `src/main/java/edu/jefferson/spine/config/EpicOAuth2Config.java`
  - `src/main/java/edu/jefferson/spine/fhir/MockFhirPatientGateway.java`
  - `src/main/java/edu/jefferson/spine/security/DevPersonaAuthController.java`
  - `src/main/java/edu/jefferson/spine/web/PatientHomeController.java`
  - `src/main/jte/patient/index.jte`
  - `src/main/jte/devLogin.jte`
  - `src/main/resources/application.properties`
  - `src/main/resources/application-dev.properties`
  - `src/main/resources/messages.properties`
  - `README.md`
  - Existing tests: `SmartAuthorizationRequestResolverTest`, `DevMockProfileTest`, and patient home assertions in `SecurityAndHtmxRequestTest` (if any depend on old markup).
- **New files to add on apply**:
  - `src/main/java/edu/jefferson/spine/config/ClockConfig.java`, `OutpatientProperties.java`, `UiProperties.java`, `MyChartProperties.java`
  - `src/main/java/edu/jefferson/spine/fhir/FhirOutpatientGateway.java`, `EpicFhirOutpatientGateway.java`, `MockFhirOutpatientGateway.java`, and immutable FHIR outpatient DTO records (`FhirAppointmentSummary`, `FhirPractitionerDetails`, `FhirPractitionerRoleDetails`, `FhirLocationDetails`, `FhirReferralSummary`)
  - `src/main/java/edu/jefferson/spine/outpatient/package-info.java` (`@NullMarked`), `SpineVisitClassifier.java`, `OutpatientCareService.java`, `OutpatientStatus.java`, and immutable view-model records (`OutpatientDashboardView`, `StatusBannerView`, `SpineVisitCardView`, `UnscheduledReferralView`)
  - `src/main/java/edu/jefferson/spine/web/PatientSpineVisitsController.java`
  - `src/main/jte/layout/patient.jte`, `src/main/jte/patient/components/statusBanner.jte`, `src/main/jte/patient/components/comingSoonCards.jte`, `src/main/jte/patient/spineVisits/list.jte`, `src/main/jte/patient/spineVisits/fragment.jte`, `src/main/jte/patient/spineVisits/index.jte`
  - Unit, WireMock, and `MockMvcTester` + Jsoup tests under `src/test/java/edu/jefferson/spine/` and R4 JSON fixtures under `src/test/resources/fhir/`
- **Preserved untouched**: `tailwind.config.js`, `DESIGN.md`, `FEASIBILITY_AND_ARCHITECTURE.md`, `screens/**`, and `layout/main.jte` (used by login, Surgeon, and Navigator views).
- **Database impact**: Adds Flyway `V2__create_spring_session.sql` (`SPRING_SESSION`, `SPRING_SESSION_ATTRIBUTES`) for Spring Session JDBC (`spring.session.jdbc.initialize-schema=never`). No clinical workflow tables are added and `V1__create_identity_and_audit.sql` remains unchanged.
- **External systems**: Requires enabling `Location.Read (R4)`, `Practitioner.Read (R4)`, and `PractitionerRole.Search (R4)` on the Epic FHIR R4 Sandbox app registration (`fhir.epic.com`).
