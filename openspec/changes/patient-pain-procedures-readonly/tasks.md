# Tasks

## 1. FHIR Gateway Extension & Configuration

- [ ] 1.1 Add immutable `FhirProcedureSummary` and `fetchProcedures(String, FhirCallContext)` to `FhirOutpatientGateway` and `HapiFhirOutpatientGateway` (`GET /Procedure?patient={id}`, ignoring `OperationOutcome`, mapping `401` to `FhirUnauthorizedException`), update gateway Javadoc from 5 to 6 methods with complete provenance/`@throws`/preconditions, and update the 4 test `StubGateway` implementations (`FhirAppointmentLoaderTest`, `OutpatientCareServiceTest`, `PhysicalTherapyServiceTest`, `PainVisitServiceTest`); verify via WireMock tests in `HapiFhirOutpatientGatewayTest`.
- [ ] 1.2 Add `spine.outpatient.pain.procedures.*` classification defaults to `PainManagementProperties` (retaining a 3-arg convenience constructor defaulting `Procedures.defaults()`, or updating direct 3-arg constructor calls in `PainManagementPropertiesTest` and `PainManagementVisitClassifierTest`) and `src/main/resources/application.properties`; verify binding in `PainManagementPropertiesTest`.

## 2. Classification, Service, Presenter, and Demo Fixtures

- [ ] 2.1 Implement package-private `PainProcedureClassifier` matching methods, `PainProcedure`, and `PainProcedureService` (all-time lookback, `completed` status only) in `edu.jefferson.spine.painmanagement` with explicit FHIR R4 provenance Javadoc (`GET /Procedure?patient={id}` and optional deduplicated `Practitioner`/`Location` enrichment reads), `@throws`, and preconditions; verify `PainProcedureClassifierTest` and `PainProcedureServiceTest` cover ESI/TFESI/MBB/RFA/Discogram matching, non-spine exclusions, `completed`-only filtering, reverse-chronological sorting, `401` propagation, and non-`401` outage wrapping.
- [ ] 2.2 Add `PainProcedureCardView` / `PainProceduresView` (with explicit FHIR R4 provenance Javadoc naming `GET /Procedure?patient={id}` and optional enrichment reads) and presenter methods on `PainManagementPresenter`, keeping `#pain-management-summary` strictly visits-only; verify formatting via unit tests (`PainManagementPresenterTest`).
- [ ] 2.3 Add a `DemoFhirSeedBundleBuilder.procedure(...)` overload supporting optional performer/location and seed `mock-proc-elena-mbb` (`Diagnostic L4–L5 Medial Branch Block`, `-45d`, performer `Dr. Priya Nair, MD`, location `Jefferson Pain Center`); verify `DemoFhirSeedBundleBuilderTest` confirms deterministic `PUT` ID, Elena's 3 `Procedure` resources, and non-spine noise preservation.

## 3. Controller & Templates

- [ ] 3.1 Add `PatientPainProceduresController` (`GET /patient/pain-management/procedures`, `#index`: `#pain-procedures` HTMX fragment or `302` to `/patient/pain-management`) using `PatientFhirCallContextResolver` with zero client-supplied `patientId`; verify security, `302`, immediate WireMock `patientId`-isolation assertion (1 call for session patient, 0 for hostile ID right after `/procedures?patientId=...`), and `401` session invalidation in `PatientPainManagementRequestTest`.
- [ ] 3.2 Add `src/main/jte/patient/painManagement/procedures.jte`, message keys in `src/main/resources/messages.properties` (zero standalone `"surgery"` copy), and replace the muted Procedures Coming Soon card on `src/main/jte/patient/painManagement/shell.jte` with live `#pain-procedures` (`hx-trigger="load"`, single page-level `<noscript>` notice linking to `/patient` without stacking duplicates, calm retry banner with spinner + `hx-disabled-elt="this"`, zero fabricated relief badges, zero inline scripts/handlers); update `PatientPainManagementRequestTest` Coming Soon count assertion (`2` -> `1`, `medications` only) and verify populated, empty, and error states via Jsoup.

## 4. Full Verification

- [ ] 4.1 Run `./mvnw spotless:apply && ./mvnw verify` and verify frontend build, JTE precompilation, Error Prone + NullAway, Spotless check, ArchUnit, Testcontainers PostgreSQL tests, and zero-error Javadoc doclint.
- [ ] 4.2 If Docker is available for HAPI, update `HapiFhirContainerIT` (`Elena Vance` `Procedure` count `2` -> `3` plus `PainProcedureService` assertions across `Elena Vance`, `Jordan Ellis`, `Robert Chen`, and `Maya Brooks`) and verify via `./mvnw verify -Phapi-it` (or record if skipped).

## Workflow follow-up

- Archive the change after implementation passes review and verification.
