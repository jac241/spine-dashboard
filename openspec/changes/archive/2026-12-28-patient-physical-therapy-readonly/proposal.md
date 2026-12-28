# Proposal

## Why

Patients exploring the Outpatient Spine Care portal currently see a muted **Physical Therapy — Coming Soon** placeholder card and have no way to view their upcoming therapy schedule, completed PT history, or active PT referrals from Epic. Stakeholders reviewing the updated Stitch mockups need a real, read-only Physical Therapy experience backed by Epic FHIR R4 (and the seeded loopback HAPI FHIR R4 demo server) before investing in manual outside-clinic logging and PostgreSQL persistence, while keeping live Outpatient typography aligned with the updated Stitch design (`font-label` + `tabular-nums`).

## What Changes

- Deliver a **read-only Physical Therapy** flow using existing Phase 1 read-only OAuth2 scopes (`patient/Appointment.read`, `patient/Practitioner.read`, `patient/PractitionerRole.read`, `patient/Location.read`, `patient/ServiceRequest.read` — no `patient/Encounter.read` scope added and no Flyway/PostgreSQL migrations):
  - Extend `FhirOutpatientGateway` and `HapiFhirOutpatientGateway` with a status-parameterized `fetchAppointments` overload supporting `booked,arrived,checked-in,fulfilled` over a configurable lookback window while preserving the existing 4-argument overload.
  - Add `PhysicalTherapyProperties` (`spine.outpatient.pt.*`: `lookback-days=180`, `completed-page-size=5`, `scheduling-phone=1-800-JEFF-NOW`, `scheduling-phone-href=18005333669`, and dedicated `classification.*` rules matching all outpatient PT with higher-precedence exclusions `Occupational Therapy`, `OT`, `Physical Medicine`, `PM&R`, exact ID overrides, and telehealth keywords).
  - Add `edu.jefferson.spine.pt` containing `PtVisitClassifier`, `PhysicalTherapyService` (three-stage JDK 27 `StructuredTaskScope` pipeline), view models, and `PhysicalTherapyDataUnavailableException`.
  - Extract a shared server-side `PatientFhirCallContextResolver` so `PatientSpineVisitsController` and the new PT controllers share Epic OAuth2 token validation and `FhirCallContext` resolution without duplication.
- Add Rails-style REST endpoints under `/patient/physical-therapy`:
  - Singular resource `GET /patient/physical-therapy/summary` (`#show`) powering the live `#pt-summary` HTMX card on `/patient` across all four PT states (always linking to `/patient/physical-therapy/sessions`), redirecting non-HTMX direct requests cleanly to `/patient`.
  - Collection resource `GET /patient/physical-therapy/sessions` (`#index`) with content negotiation: non-HTMX requests return the instant mobile shell with a contextual detail header and loading skeleton (`hx-get="/patient/physical-therapy/sessions" hx-trigger="load"`); `HX-Request: true` returns the full PT content fragment; `HX-Request: true` with `?completed=true&page={n}` returns the stateless next 5 completed session cards plus the updated `"Show More"` button (removed on the final page).
- Update `layout/patient.jte` to remove the header Refresh button, `#spine-visits-refresh-indicator`, and `patient.header.refresh` (leaving `app.js` untouched while HTMX slots auto-load via `hx-trigger="load"` and inline error banners retain their `Try Again` buttons), and support both the top-level outpatient header and a contextual sub-page header (`<-` back to `/patient`, `Physical Therapy` title + patient subtitle, sync pill, Sign Out, omitting the 3-tab Demo Care-Phase Switcher).
- Replace the muted Physical Therapy card in `comingSoonCards.jte` with the live parallel `#pt-summary` HTMX slot on `/patient` (and `patient/spineVisits/index.jte`), keeping **Pain Management** and **Symptom & Pain Mapper** muted.
- Keep write and relief UI elements from the Stitch mockups visible-but-disabled as a stakeholder preview (`Log PT Session` form card with `Coming Soon` badge and empty values, disabled `+ Log Visit` button, and disabled Symptom Relief row/slider labeled `Not yet rated` / `Coming Soon`) with zero fabricated clinical percentages.
- Align live Outpatient typography in `src/main/jte/patient/spineVisits/list.jte` (replacing its 3 `font-mono` usages) and all new PT templates to `font-label` + `tabular-nums`, matching the updated Stitch mockups.
- Expand Demo Mode charts in `DemoFhirSeedBundleBuilder`, `DemoPersonaFixtures`, `DemoPersonaAuthController`, and `demoLogin.jte`: enrich `Elena Vance` with 2 upcoming + 12 completed (`fulfilled`) Moss-Magee PT sessions spread across ~90 days (3 pages: `5 + 5 + 2`), preserve `Robert Chen` (upcoming PT only) and `Jordan Ellis` (active PT referral, zero PT appointments), and add a 6th demo persona / 4th patient persona **`Maya Brooks`** (`patient-no-pt`, `mock-maya-brooks` / `MRN778899`) with 1 upcoming Spine Visit (`Dr. Marcus Thorne, MD`), 0 PT appointments, and 0 PT referrals.

Manual outside-clinic PT session logging, location autocomplete, relief percentage persistence, and Flyway migrations are explicitly deferred to a follow-up change.

## Capabilities

### New Capabilities

- `patient-physical-therapy`: Read-only patient Physical Therapy summary and sessions experience with Rails-style singular/collection endpoints, instant shell content negotiation, stateless 5-item completed session pagination, configurable outpatient PT classification with exclusions, concurrent 180-day `Appointment.Search` FHIR R4 pipeline, active PT referral fallback, and disabled preview controls without fake clinical data.

### Modified Capabilities

- `patient-outpatient-view`: Remove the header Refresh button (slots auto-load via `hx-trigger="load"` and inline error banners retain their HTMX `Try Again` buttons), parameterize `layout/patient.jte` for contextual sub-page headers without the Demo Care-Phase Switcher, replace the muted Physical Therapy placeholder card with the live `#pt-summary` HTMX slot linking to `/patient/physical-therapy/sessions`, update timestamp/numeric formatting from monospace to `font-label` + `tabular-nums`, and document `Maya Brooks` demo behavior.
- `demo-fhir-server`: Expand `Elena Vance` in `DemoFhirSeedBundleBuilder` to 2 upcoming + 12 completed (`fulfilled`) Moss-Magee PT appointments over ~90 days and add a 4th synthetic patient chart, `Maya Brooks` (`mock-maya-brooks` / `MRN778899`), with 1 upcoming Spine Visit and zero PT appointments or referrals.
- `authentication-and-rbac`: Expand `/demo/login` and `POST /demo/session` from 5 to 6 demo personas by adding `patient-no-pt` (`Maya Brooks` — scheduled Spine Visit, no Epic PT records) with distinct synthetic `fhir_patient_id` and MRN.

## Impact

- **Config & properties:** New `PhysicalTherapyProperties`, updates to `src/main/resources/application.properties` and `src/main/resources/messages.properties`.
- **FHIR & Demo layer (`edu.jefferson.spine.fhir`):** Status-parameterized `fetchAppointments` overload on `FhirOutpatientGateway` and `HapiFhirOutpatientGateway`; expanded `DemoPersonaFixtures` and `DemoFhirSeedBundleBuilder`.
- **Domain service (`edu.jefferson.spine.pt`):** New `@NullMarked` package with `PtVisitClassifier`, `PhysicalTherapyService`, `PhysicalTherapyDataUnavailableException`, and immutable view records (`PtSummaryView`, `PtSessionsView`, `PtSessionCardView`, `PtReferralView`, `PtStatus`).
- **Web, security & templates (`edu.jefferson.spine.web`, `edu.jefferson.spine.security`, `src/main/jte`):** Shared `PatientFhirCallContextResolver`, new `PatientPhysicalTherapySummaryController` and `PatientPhysicalTherapySessionsController`, updated `PatientSpineVisitsController` and `DemoPersonaAuthController`, parameterized `layout/patient.jte` (header Refresh button removed), new PT JTE templates under `src/main/jte/patient/physicalTherapy/`, updated `patient/index.jte`, `patient/spineVisits/index.jte`, `patient/components/comingSoonCards.jte`, `patient/spineVisits/list.jte`, and `demoLogin.jte`.
- **Tests:** Unit, WireMock, `MockMvcTester`/Jsoup, and `DemoFhirSeedBundleBuilderTest` updates plus new PT test suites; no new Maven dependencies or database migrations.
- **Preserved untouched:** `tailwind.config.js`, `DESIGN.md`, `FEASIBILITY_AND_ARCHITECTURE.md`, `screens/**`, `src/main/resources/static/js/app.js`, `src/main/jte/layout/main.jte`, `src/main/resources/db/migration/*`, `src/main/resources/application-epic.properties`, and existing Phase 1 OAuth2 scopes in `EpicOAuth2Config`.
