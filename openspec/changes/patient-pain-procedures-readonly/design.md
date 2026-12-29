# Design

## Context

Depends on `patient-pain-management-visits-readonly` (Change 1). `EpicOAuth2Config.PHASE_1_READ_ONLY_SCOPES` already includes `patient/Procedure.read`. `DemoFhirSeedBundleBuilder` already seeds `mock-proc-elena-esi` (`Lumbar Epidural Steroid Injection`), `mock-proc-elena-colonoscopy`, `mock-proc-jordan-pt-eval`, `mock-proc-robert-discogram`, `mock-proc-robert-appendectomy`, and `mock-proc-maya-ecg`.

## Goals / Non-Goals

**Goals:**
- Keep Pain Procedures fully isolated in `#pain-procedures` so Epic `Procedure` latency or errors never block `#pain-visits`.
- Reuse `FhirCallScope`, `FhirClientFactory`, `FhirTermMatcher`, and `PatientFhirCallContextResolver` for consistent `401` handling, timeouts, and Epic/Demo routing.
- Surface authentic Epic `Procedure` records with zero fabricated clinical outcomes.

**Non-Goals:**
- Manual outside procedure entry/editing (Change 5).
- Persisting `Still Active` / `Wore Off` / `No Relief` or relief ratings on Epic procedures (Change 6).
- Querying `MedicationRequest` (Change 3).

## Decisions

### 1. Gateway Extension: `FhirOutpatientGateway.fetchProcedures`
- Expand `FhirOutpatientGateway` from 5 to 6 methods by adding `List<FhirProcedureSummary> fetchProcedures(String fhirPatientId, FhirCallContext callContext)` calling `GET /Procedure?patient={id}` via `FhirClientFactory` (update gateway Javadoc to reflect 6 methods and update the 4 test `StubGateway` implementations: `FhirAppointmentLoaderTest`, `OutpatientCareServiceTest`, `PhysicalTherapyServiceTest`, and `PainVisitServiceTest`).
- Map `id`, `status`, `code.text` / `coding.display`, `performedDateTime` or `performedPeriod.start`, first performer reference/display, `location` reference/display, and `bodySite` text into immutable `FhirProcedureSummary`.
- Ignore `OperationOutcome` bundle entries via `BundleUtil.toListOfResourcesOfType(...)`; map HTTP `401` to `FhirUnauthorizedException`.

### 2. Default Classification Rules (`spine.outpatient.pain.procedures.*`)
- Add nested `@DefaultValue Procedures procedures` configuration on `PainManagementProperties` and retain a 3-arg convenience constructor (defaulting `Procedures.defaults()`) or update direct 3-arg constructor calls in `PainManagementPropertiesTest` and `PainManagementVisitClassifierTest`.
- Keep `PainProcedureClassifier` matching methods package-private per `AGENTS.md` minimal visibility (only callers inside `edu.jefferson.spine.painmanagement` invoke them).
- **Inclusions (`keywords`):** `Epidural`, `ESI`, `TFESI`, `Medial Branch Block`, `Radiofrequency Ablation`, `RFA`, `Facet`, `Trigger Point`, `Discogram`, `Nerve Block`, `Spine Injection`, `Caudal`, `Sacroiliac Injection`, `SI Joint Injection`.
- **Higher-precedence exclusions (`exclusions`):** `Colonoscopy`, `Appendectomy`, `Electrocardiogram`, `ECG`, `EKG`, `Physical Therapy`, `PT`, `Cataract`.
- Reuse `FhirTermMatcher` for word-boundary matching on short tokens (`ESI`, `RFA`, `PT`, `ECG`, `EKG`).

### 3. Enrichment & Sorting (`PainProcedureService`)
- Filter to `completed` status only (see Settled Decisions below).
- Run `Practitioner` / `Location` enrichment concurrently via `FhirAppointmentLoader` / `FhirCallScope` only when FHIR references are present on matched procedures and display text is absent (optional lightweight pass to keep calls minimal).
- Document exact FHIR R4 interactions (`GET /Procedure?patient={id}` plus optional deduplicated `GET /Practitioner/{id}` and `GET /Location/{id}` enrichment reads) in provenance Javadoc on `PainProcedure`, `PainProcedureCardView`, `PainProceduresView`, and `PainProcedureService`.
- Sort reverse-chronologically by `performedAt` (nulls last), then deterministic FHIR ID.

### 4. Demo Fixtures
- Keep `mock-proc-elena-esi` (`-90d`) and `mock-proc-elena-colonoscopy` (`-180d`) untouched; add a `DemoFhirSeedBundleBuilder.procedure(...)` overload supporting optional performer/location and seed `mock-proc-elena-mbb` (`Diagnostic L4–L5 Medial Branch Block`, `-45d`) with performer `Dr. Priya Nair, MD` and location `Jefferson Pain Center` so Elena displays 2 matched procedures newest-first (bringing her total seeded `Procedure` count from `2` to `3`; update `HapiFhirContainerIT`).

## Risks / Trade-offs

- **Epic tenants returning broad surgical history on `GET /Procedure?patient={id}`:** Mitigated by strict `PainProcedureClassifier` inclusions + exclusions and reverse-chronological ordering.
- **Unparsed `performedString` / `performedPeriod` variants in Epic R4:** Handle `performedDateTime`, `performedPeriod.start`, and leave `performedAt` nullable gracefully.

## Settled Decisions (Updated After Change 1)

1. **Procedure lookback cutoff:** **All-time (no date cutoff)** — spinal injections from 1–2+ years ago remain clinically relevant to surgeons.
2. **Procedure status filter:** **`completed` only** — omit `in-progress`, `entered-in-error`, `not-done`, and `preparation`.
3. **Summary card integration:** **Defer until Change 5/6** — keep `#pain-management-summary` strictly visits/referral-only during Change 2 so Change 1's summary contract and tests (`PainManagementPresenterTest`, `PatientPainManagementRequestTest`) remain intact.
