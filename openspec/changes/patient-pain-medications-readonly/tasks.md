# Tasks

## 1. FHIR Gateway Extension & Configuration

- [ ] 1.1 Add immutable `FhirMedicationRequestSummary` and `fetchMedicationRequests(String, FhirCallContext)` to `FhirOutpatientGateway` and `HapiFhirOutpatientGateway` (`GET /MedicationRequest?patient={id}`, handling `medicationCodeableConcept` and `medicationReference.display` fallback, ignoring `OperationOutcome`, mapping `401` to `FhirUnauthorizedException`) with complete Javadoc provenance/`@throws`/preconditions; verify via WireMock tests in `HapiFhirOutpatientGatewayTest`.
- [ ] 1.2 Add `spine.outpatient.pain.medications.*` classification defaults to `PainManagementProperties` and `src/main/resources/application.properties`; verify binding in `PainManagementPropertiesTest`.

## 2. Classification, Service, Presenter, and Demo Fixtures

- [ ] 2.1 Implement `PainMedicationClassifier`, `PainMedication`, and `PainMedicationService` in `edu.jefferson.spine.painmanagement` (with explicit clinical-safety Javadoc confirming holds are never auto-computed from `MedicationRequest`); verify `PainMedicationClassifierTest` and `PainMedicationServiceTest` cover pain med inclusions, maintenance/anticoagulant exclusions, status filtering (`active`, `completed`, `stopped`), sorting, `401` propagation, and non-`401` outage wrapping.
- [ ] 2.2 Add `PainMedicationCardView` / `PainMedicationsView` and presenter methods on `PainManagementPresenter`, and verify formatting via unit tests (`PainManagementPresenterTest`).
- [ ] 2.3 Add `Methylprednisolone Dosepak` (`completed`), `Meloxicam 15 mg` (`stopped`), and `Cyclobenzaprine 5 mg` (`stopped`) to `Elena Vance` in `DemoFhirSeedBundleBuilder`, and verify `DemoFhirSeedBundleBuilderTest` confirms existing `Apixaban`/`Atorvastatin` noise remains intact.

## 3. Controller & Templates

- [ ] 3.1 Add `PatientPainMedicationsController` (`GET /patient/pain-management/medications`, `#index`: `#pain-medications` HTMX fragment or `302` to `/patient/pain-management`) using `PatientFhirCallContextResolver` with zero client-supplied `patientId`; verify security, `302`, and `401` invalidation in `PatientPainManagementRequestTest`.
- [ ] 3.2 Add `src/main/jte/patient/painManagement/medications.jte`, message keys in `src/main/resources/messages.properties`, and replace the muted Medications Coming Soon card on `src/main/jte/patient/painManagement/shell.jte` with live `#pain-medications` (`hx-trigger="load"`, calm retry banner with spinner + `hx-disabled-elt="this"`, zero fabricated relief pills, zero hold text, zero inline scripts/handlers); verify populated, empty, and error states via Jsoup in `PatientPainManagementRequestTest`.

## 4. Full Verification

- [ ] 4.1 Run `./mvnw spotless:apply && ./mvnw verify` and verify frontend build, JTE precompilation, Error Prone + NullAway, Spotless check, ArchUnit, Testcontainers PostgreSQL tests, and zero-error Javadoc doclint.
- [ ] 4.2 If Docker is available for HAPI, verify seeded `#pain-medications` filtering via `./mvnw verify -Phapi-it` (or record if skipped).

## Workflow follow-up

- Archive the change after implementation passes review and verification.
