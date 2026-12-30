# Proposal

## Why

After Pain Visits (Change 1) and Pain Procedures (Change 2), the remaining muted card on `/patient/pain-management` is **Medications Tried — Coming Soon**. `EpicOAuth2Config.PHASE_1_READ_ONLY_SCOPES` already authorizes `patient/MedicationRequest.read`, and `DemoFhirSeedBundleBuilder` already seeds spine pain and non-pain medications across all four demo personas. Adding read-only active `community`/`discharge` `MedicationRequest` reads completes the entire read-only Pain Management experience before introducing any local PostgreSQL tables.

## What Changes

- Extend `FhirOutpatientGateway` and `HapiFhirOutpatientGateway` with `fetchMedicationRequests(String fhirPatientId, FhirCallContext callContext)` querying `GET /MedicationRequest?patient={id}&status=active&category=community,discharge`, reusing already-authorized `patient/MedicationRequest.read` scope (zero OAuth2 scope changes and zero Flyway/PostgreSQL migrations), HAPI built-in pagination via `HapiFhirOutpatientGateway.fetchAllPages(...)`, required in-memory `#contained` `Medication` lookup (zero `GET /Medication/{id}` calls), and the FHIR R4 mapping conventions codified in `AGENTS.md`.
- Add `FhirMedicationRequestSummary` DTO in `edu.jefferson.spine.fhir` (carrying `medicationLabels`, `medicationDisplay` skipping numeric-only identifiers, `categories` preserving coding displays/text when coding codes are absent, `status`, `intent`, `doNotPerform`, `dosageInstruction` preferring `patientInstruction` then `text`, `authoredOn`, and inline `requesterDisplay`) and configurable `spine.outpatient.pain.medications.*` inclusion/exclusion lists on `PainManagementProperties` (49 generic + spine brand aliases including Schedule II opioids for chronic spine pain patients, 22 higher-precedence exclusions including `Aspirin` and common anticoagulants/antiplatelets; preserving `@ConstructorBinding` and existing 3-arg and 4-arg convenience constructors).
- Add `PainMedicationClassifier` matching spine/pain pharmacotherapy (neuropathic agents, NSAIDs, oral steroids, muscle relaxants, analgesics, topical lidocaine, Schedule II opioids, and common brand aliases) while excluding unrelated maintenance medications, `Aspirin`, and anticoagulants/antiplatelets (**never** auto-computing anticoagulant holds from `MedicationRequest`).
- Add `PainMedicationService` (defensively filtering to `status=active`, excluding negated `doNotPerform=true` orders, `category` in `community`/`discharge` or empty, excluding `proposal`/`option` intents while keeping `order`/`plan`/absent, preserving prescriber `dosageInstruction` verbatim, keeping 1:1 `MedicationRequest` rows sorted by `authoredOn` descending nulls last then FHIR ID) and `PatientPainMedicationsController` (`GET /patient/pain-management/medications`, `#index`: `#pain-medications` HTMX fragment on `HX-Request: true`, or `302` redirect to `/patient/pain-management` on direct non-HTMX navigation).
- Replace the muted `Medications Tried — Coming Soon` card on `patient/painManagement/shell.jte` with the independent `#pain-medications` HTMX slot (`hx-get="/patient/pain-management/medications"`, `hx-trigger="load"`), removing `<section data-pain-coming-soon-section>` entirely so all three live read-only slots (`#pain-visits`, `#pain-procedures`, `#pain-medications`) sit above the single page-level `<noscript>` notice. Title the section **Active Pain Medications** (empty copy: `"No active pain medications synced from Epic"`). Cards display medication title, verbatim prescriber dosage instruction (when present), `authoredOn` date (`tabular-nums`, when present), and prescriber (`requesterDisplay`, when present) — **no `Epic Synced` badge**, **no `Active` pill**, zero fabricated relief pills, zero cycling JS buttons, and zero app-computed hold guidance.
- Update `DemoFhirSeedBundleBuilder` to tag all seeded `MedicationRequest` entries with `category=community` (`http://terminology.hl7.org/CodeSystem/medicationrequest-category`), enrich `Elena Vance` with 2 `active` pain meds (`mock-med-elena-gabapentin`, `mock-med-elena-meloxicam`) and 2 non-active status-filter noise meds (`mock-med-elena-methylprednisolone` `completed`, `mock-med-elena-cyclobenzaprine` `stopped`) carrying `Clock`-relative `authoredOn`, dosage instructions, and `requester` display while preserving `Apixaban` and `Atorvastatin`, and replace `Maya Brooks`'s `mock-med-maya-ibuprofen` with `mock-med-maya-vitamind` (`Vitamin D3 1000 IU oral capsule`) so `Maya Brooks` demonstrates the `#pain-medications` empty state in live demos.

## Capabilities

### New Capabilities

_(none)_

### Modified Capabilities

- `patient-pain-management`: Update the shell requirement to remove the final `Coming Soon` card (`data-pain-coming-soon-section`) and add the live, strictly read-only `#pain-medications` HTMX section (`Active Pain Medications`) backed by paginated active `community`/`discharge` FHIR R4 `MedicationRequest` reads, configurable pain-medication classification, and clinical-safety invariants.
- `demo-fhir-server`: Tag all seeded `MedicationRequest` resources with `category=community`, enrich `Elena Vance` with 2 active and 2 non-active pain medications (with `Clock`-relative `authoredOn`, dosage instructions, and `requester` display) alongside existing `Apixaban` and `Atorvastatin` entries, and replace `Maya Brooks`'s `Ibuprofen` with `Vitamin D3 1000 IU` for live empty-state coverage.

## Impact

- **FHIR layer (`edu.jefferson.spine.fhir`):** New `FhirMedicationRequestSummary`; new `fetchMedicationRequests` on `FhirOutpatientGateway` and `HapiFhirOutpatientGateway` (reusing `fetchAllPages` and `dateTimeToInstant`, plus in-memory `#contained` `Medication` lookup); updated `DemoFhirSeedBundleBuilder`.
- **Config (`edu.jefferson.spine.config`, `application.properties`):** Nested `medications` classification rules on `PainManagementProperties` (`spine.outpatient.pain.medications.*`), keeping `@ConstructorBinding` on the 5-arg canonical constructor and preserving 3-arg and 4-arg convenience constructors.
- **Domain (`edu.jefferson.spine.painmanagement`):** New `PainMedicationClassifier`, `PainMedication`, and `PainMedicationService`.
- **Web & templates (`edu.jefferson.spine.web`, `src/main/jte/patient/painManagement/`):** New `PatientPainMedicationsController`, presenter mapping on `PainManagementPresenter`, new `medications.jte`, updated `shell.jte` (no Coming Soon section) and `messages.properties`.
- **Tests:** WireMock pagination/error/mapping/`#contained` tests in `HapiFhirOutpatientGatewayTest`, `PainMedicationClassifierTest`, `PainMedicationServiceTest`, `PainManagementPresenterTest`, `PainManagementPropertiesTest`, updated `DemoFhirSeedBundleBuilderTest`, `PatientPainManagementRequestTest`, and `HapiFhirContainerIT`.
- **Database:** Zero Flyway migrations and zero schema changes.
- **Out of scope:** Change 7 (`patient-pain-manual-medications`) remains untouched until revisited separately.
