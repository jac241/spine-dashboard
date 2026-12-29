# Tasks

## 1. FHIR Gateway Extension & Configuration

- [ ] 1.1 Add immutable `FhirProcedureSummary` and `fetchProcedures(String, FhirCallContext)` to `FhirOutpatientGateway` and `HapiFhirOutpatientGateway` (`GET /Procedure?patient={id}`, ignoring `OperationOutcome`, mapping `401` to `FhirUnauthorizedException`) with complete Javadoc provenance/`@throws`/preconditions; verify via WireMock tests in `HapiFhirOutpatientGatewayTest`.
- [ ] 1.2 Add `spine.outpatient.pain.procedures.*` classification defaults to `PainManagementProperties` and `src/main/resources/application.properties`; verify binding in `PainManagementPropertiesTest`.

## 2. Classification, Service, Presenter, and Demo Fixtures

- [ ] 2.1 Implement `PainProcedureClassifier`, `PainProcedure`, and `PainProcedureService` in `edu.jefferson.spine.painmanagement` with complete Javadoc provenance/`@throws`/preconditions; verify `PainProcedureClassifierTest` and `PainProcedureServiceTest` cover ESI/TFESI/MBB/RFA/Discogram matching, non-spine exclusions, reverse-chronological sorting, `401` propagation, and non-`401` outage wrapping.
- [ ] 2.2 Add `PainProcedureCardView` / `PainProceduresView` and presenter methods on `PainManagementPresenter`, and verify formatting via unit tests (`PainManagementPresenterTest`).
- [ ] 2.3 Add `mock-proc-elena-mbb` (`Diagnostic L4–L5 Medial Branch Block`, `-45d`) to `DemoFhirSeedBundleBuilder` and verify `DemoFhirSeedBundleBuilderTest` confirms deterministic `PUT` ID and non-spine noise preservation.

## 3. Controller & Templates

- [ ] 3.1 Add `PatientPainProceduresController` (`GET /patient/pain-management/procedures`, `#index`: `#pain-procedures` HTMX fragment or `302` to `/patient/pain-management`) using `PatientFhirCallContextResolver` with zero client-supplied `patientId`; verify security, `302`, and `401` invalidation in `PatientPainManagementRequestTest`.
- [ ] 3.2 Add `src/main/jte/patient/painManagement/procedures.jte`, message keys in `src/main/resources/messages.properties`, and replace the muted Procedures Coming Soon card on `src/main/jte/patient/painManagement/shell.jte` with live `#pain-procedures` (`hx-trigger="load"`, calm retry banner with spinner + `hx-disabled-elt="this"`, zero fabricated relief badges, zero inline scripts/handlers); verify populated, empty, and error states via Jsoup in `PatientPainManagementRequestTest`.

## 4. Full Verification

- [ ] 4.1 Run `./mvnw spotless:apply && ./mvnw verify` and verify frontend build, JTE precompilation, Error Prone + NullAway, Spotless check, ArchUnit, Testcontainers PostgreSQL tests, and zero-error Javadoc doclint.
- [ ] 4.2 If Docker is available for HAPI, verify seeded `#pain-procedures` filtering via `./mvnw verify -Phapi-it` (or record if skipped).

## Workflow follow-up

- Archive the change after implementation passes review and verification.
