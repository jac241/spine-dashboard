# Tasks

## 1. Configuration, Cross-Domain Exclusions, and Classifier

- [x] 1.1 Add `PainManagementProperties` (`@ConfigurationProperties(prefix = "spine.outpatient.pain")`) and defaults in `src/main/resources/application.properties`; update Spine Visits exclusions (`PM&R`, `PMR`, `Physical Medicine`, `Physiatry`) in `OutpatientProperties` + `application.properties` and PT exclusions (`PMR`, `Physiatry`) in `PhysicalTherapyProperties` + `application.properties`; verify binding and exclusion defaults via `PainManagementPropertiesTest`, `SpineVisitClassifierTest`, and `PhysicalTherapyVisitClassifierTest`.
- [x] 1.2 Create `@NullMarked` package `edu.jefferson.spine.painmanagement` with `PainManagementVisitClassifier` delegating to `FhirVisitClassifier` with full Javadoc provenance/`@throws`/preconditions; verify `PainManagementVisitClassifierTest` covers Pain/PM&R inclusions, raw `Anesthesiology` omission, and higher-precedence exclusions (`PT`, `OT`, `PAT`, `Palliative`, `Hospice`, `Obstetric`).

## 2. Domain Service, Presenter, and Demo Fixtures

- [x] 2.1 Implement `PainVisitStatus`, `PainVisit`, `PainReferral`, `PainVisitsOverview`, `PainVisitsSummary`, and `PainVisitService` reusing Change 0's shared upcoming-visit/conditional-referral helper (upcoming only, `ServiceRequest` fallback only when empty, `401` propagation, non-`401` `FhirDataUnavailableException`); verify via `PainVisitServiceTest` covering `VISIT_SCHEDULED` (1 and `> 1`), `READY_TO_SCHEDULE`, `NOT_SCHEDULED`, `ServiceRequest` skipping, `401` sibling cancellation, and non-`401` outage.
- [x] 2.2 Implement `PainManagementPresenter` and immutable view models in `edu.jefferson.spine.web.presenter` reusing `ClinicalDisplayFormatter`, and verify unit tests cover single vs. multi-visit headings/badges, maps/telehealth/PreCheck-In resolution, and zero placeholder procedure/medication counts.
- [x] 2.3 Add `mock-ref-jordan-pain-active` (`status=active`) and `mock-ref-jordan-pain-completed` (`status=completed`) for `Jordan Ellis` in `DemoFhirSeedBundleBuilder`, and verify `DemoFhirSeedBundleBuilderTest` confirms Pain referral seeding without altering Spine Visits or PT fixture counts.

## 3. Controllers, Templates, and Patient Home Integration

- [x] 3.1 Add `PatientPainManagementController` (`GET /patient/pain-management` instant shell), `PatientPainVisitsController` (`GET /patient/pain-management/visits`, `#visits` HTMX fragment or `302`), and `PatientPainManagementSummaryController` (`GET /patient/pain-management/summary`, `#summary` HTMX fragment or `302`) using `PatientFhirCallContextResolver` and zero client-supplied `patientId` parameters; verify security (`401` `HX-Redirect: /login`), `patientId` ignoring, `302` redirects, and `401` session invalidation in `PatientPainManagementRequestTest`.
- [x] 3.2 Create `src/main/jte/patient/painManagement/{shell,visits,summary}.jte` and message keys in `src/main/resources/messages.properties` (contextual header without Demo switcher, muted `Coming Soon` cards for Procedures & Medications, strictly read-only `#pain-visits` using `upcomingVisitCard.jte` with no disabled write button, inline retry banners with spinner + `hx-disabled-elt="this"`, zero inline scripts or `on*` handlers), and verify all three states + multi-visit display via Jsoup assertions in `PatientPainManagementRequestTest`.
- [x] 3.3 Replace the muted Pain Management card in `src/main/jte/patient/components/comingSoonCards.jte` with the live `#pain-management-summary` HTMX slot (`hx-get="/patient/pain-management/summary"`, `hx-trigger="load"`) in `src/main/jte/patient/index.jte` and `src/main/jte/patient/spineVisits/index.jte` (leaving only `Symptom & Pain Mapper` muted); verify updated assertions in `PatientOutpatientRequestTest`.

## 4. End-to-End Verification

- [x] 4.1 Run `./mvnw spotless:apply && ./mvnw verify` and verify frontend build, JTE precompilation, Error Prone + NullAway, Spotless check, ArchUnit (`ArchitectureRulesTest`), all tests against Testcontainers PostgreSQL, and zero-error Javadoc doclint.
- [x] 4.2 If Docker is available for the real HAPI sidecar, verify live seeded Pain Management states for `Elena Vance`, `Jordan Ellis`, `Robert Chen`, and `Maya Brooks` via `./mvnw verify -Phapi-it` (or record if skipped).

## Workflow follow-up

- Archive the change after implementation passes review and verification.
