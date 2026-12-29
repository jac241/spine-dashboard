# Proposal

## Why

After Pain Visits (Change 1) and Pain Procedures (Change 2), the remaining muted card on `/patient/pain-management` is **Medications Tried — Coming Soon**. `EpicOAuth2Config.PHASE_1_READ_ONLY_SCOPES` already authorizes `patient/MedicationRequest.read`, and `DemoFhirSeedBundleBuilder` already seeds spine pain and non-pain medications across all four demo personas. Adding read-only `MedicationRequest` reads completes the entire read-only Pain Management experience before introducing any local PostgreSQL tables.

## What Changes

- Extend `FhirOutpatientGateway` and `HapiFhirOutpatientGateway` with `fetchMedicationRequests(String fhirPatientId, FhirCallContext callContext)` (`GET /MedicationRequest?patient={id}`), reusing already-authorized `patient/MedicationRequest.read` scope (zero OAuth2 scope changes and zero Flyway/PostgreSQL migrations).
- Add `FhirMedicationRequestSummary` DTO in `edu.jefferson.spine.fhir` and configurable `spine.outpatient.pain.medications.*` inclusion/exclusion lists on `PainManagementProperties`.
- Add `PainMedicationClassifier` matching spine/pain pharmacotherapy (neuropathic agents, NSAIDs, oral steroids, muscle relaxants, analgesics, topical lidocaine) while excluding unrelated maintenance medications (statins, antihypertensives, antihistamines, anticoagulants — **never** auto-computing anticoagulant holds from `MedicationRequest`).
- Add `PainMedicationService` and `PatientPainMedicationsController` (`GET /patient/pain-management/medications`, `#index`: `#pain-medications` HTMX fragment on `HX-Request: true`, or `302` redirect to `/patient/pain-management` on direct non-HTMX navigation).
- Replace the muted `Medications Tried — Coming Soon` card on `patient/painManagement/shell.jte` with the independent `#pain-medications` HTMX slot (`hx-get="/patient/pain-management/medications"`, `hx-trigger="load"`). Strictly read-only with zero fabricated relief pills or cycling JS buttons.
- Enrich `Elena Vance` in `DemoFhirSeedBundleBuilder` with realistic spine pain medication history (`Methylprednisolone Dosepak` completed, `Meloxicam 15 mg` stopped, `Cyclobenzaprine 5 mg` stopped) alongside existing `Gabapentin`, `Apixaban` (noise, never turned into holds), and `Atorvastatin` (noise).

## Capabilities

### New Capabilities

_(none)_

### Modified Capabilities

- `patient-pain-management`: Replace the muted Medications placeholder on `/patient/pain-management` with a live, strictly read-only `#pain-medications` HTMX section backed by FHIR R4 `MedicationRequest` reads, configurable pain-medication classification, and clinical-safety invariants.
- `demo-fhir-server`: Enrich `Elena Vance` with `Methylprednisolone Dosepak`, `Meloxicam`, and `Cyclobenzaprine` `MedicationRequest` entries alongside existing `Gabapentin`, `Apixaban`, and `Atorvastatin` entries.

## Impact

- **FHIR layer (`edu.jefferson.spine.fhir`):** New `FhirMedicationRequestSummary`; new `fetchMedicationRequests` on `FhirOutpatientGateway` and `HapiFhirOutpatientGateway`; updated `DemoFhirSeedBundleBuilder`.
- **Config (`edu.jefferson.spine.config`, `application.properties`):** Nested `medications` classification rules on `PainManagementProperties` (`spine.outpatient.pain.medications.*`).
- **Domain (`edu.jefferson.spine.painmanagement`):** New `PainMedicationClassifier`, `PainMedication`, and `PainMedicationService`.
- **Web & templates (`edu.jefferson.spine.web`, `src/main/jte/patient/painManagement/`):** New `PatientPainMedicationsController`, presenter mapping on `PainManagementPresenter`, new `medications.jte`, updated `shell.jte` and `messages.properties`.
- **Tests:** WireMock tests in `HapiFhirOutpatientGatewayTest`, `PainMedicationClassifierTest`, `PainMedicationServiceTest`, updated `DemoFhirSeedBundleBuilderTest`, and `PatientPainManagementRequestTest`.
- **Database:** Zero Flyway migrations and zero schema changes.
