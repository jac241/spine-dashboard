# Proposal

## Why

Once upcoming Pain Management visits and referrals are live (Change 1), patients still see a muted **Procedures & Injections — Coming Soon** card on `/patient/pain-management` even though Epic already authorizes `patient/Procedure.read` in `PHASE_1_READ_ONLY_SCOPES` and `DemoFhirSeedBundleBuilder` already seeds spine pain procedures. Adding read-only FHIR `Procedure` reads replaces that placeholder with real synced injection/block history before introducing local manual logging or relief ratings.

## What Changes

- Extend `FhirOutpatientGateway` and `HapiFhirOutpatientGateway` with `fetchProcedures(String fhirPatientId, FhirCallContext callContext)` (`GET /Procedure?patient={id}`), reusing already-authorized `patient/Procedure.read` scope (zero OAuth2 scope changes and zero Flyway/PostgreSQL migrations).
- Add `FhirProcedureSummary` DTO in `edu.jefferson.spine.fhir` and configurable `spine.outpatient.pain.procedures.*` inclusion/exclusion lists on `PainManagementProperties`.
- Add `PainProcedureClassifier` (matching ESI, TFESI, Epidural, Medial Branch Block, Radiofrequency Ablation, RFA, Facet, Trigger Point, Discogram, Nerve Block, and Spine Injection while excluding non-spine/non-pain procedures such as Colonoscopy, Appendectomy, Electrocardiogram, ECG, and Physical Therapy Evaluation) and `PainProcedureService` (concurrent `Practitioner`/`Location` enrichment where referenced, reverse-chronological sort, `401` sibling cancellation, non-`401` `FhirDataUnavailableException`).
- Add `PatientPainProceduresController` (`GET /patient/pain-management/procedures`, `#index`: `#pain-procedures` HTMX fragment on `HX-Request: true`, or `302` redirect to `/patient/pain-management` on direct non-HTMX navigation).
- Replace the muted `Procedures & Injections — Coming Soon` card on `patient/painManagement/shell.jte` with the independent `#pain-procedures` HTMX slot (`hx-get="/patient/pain-management/procedures"`, `hx-trigger="load"`). Strictly read-only with zero fabricated relief percentages, durations, or pain deltas.
- Enrich `Elena Vance` in `DemoFhirSeedBundleBuilder` with a 2nd spine pain procedure (`Diagnostic L4–L5 Medial Branch Block`) alongside her existing `Lumbar Epidural Steroid Injection` and `Screening Colonoscopy` noise.

## Capabilities

### New Capabilities

_(none)_

### Modified Capabilities

- `patient-pain-management`: Replace the muted Procedures placeholder on `/patient/pain-management` with a live, strictly read-only `#pain-procedures` HTMX section backed by FHIR R4 `Procedure` reads and configurable spine-pain procedure classification.
- `demo-fhir-server`: Seed a 2nd spine pain `Procedure` (`Diagnostic L4–L5 Medial Branch Block`) for `Elena Vance` alongside the existing `Lumbar Epidural Steroid Injection` and non-spine `Screening Colonoscopy` noise.

## Impact

- **FHIR layer (`edu.jefferson.spine.fhir`):** New `FhirProcedureSummary`; new `fetchProcedures` on `FhirOutpatientGateway` and `HapiFhirOutpatientGateway`; updated `DemoFhirSeedBundleBuilder`.
- **Config (`edu.jefferson.spine.config`, `application.properties`):** Nested `procedures` classification rules on `PainManagementProperties` (`spine.outpatient.pain.procedures.*`).
- **Domain (`edu.jefferson.spine.painmanagement`):** New `PainProcedureClassifier`, `PainProcedure`, and `PainProcedureService`.
- **Web & templates (`edu.jefferson.spine.web`, `src/main/jte/patient/painManagement/`):** New `PatientPainProceduresController`, presenter mapping on `PainManagementPresenter`, new `procedures.jte`, updated `shell.jte` and `messages.properties`.
- **Tests:** WireMock tests in `HapiFhirOutpatientGatewayTest`, `PainProcedureClassifierTest`, `PainProcedureServiceTest`, updated `DemoFhirSeedBundleBuilderTest`, and `PatientPainManagementRequestTest`.
- **Database:** Zero Flyway migrations and zero schema changes.
