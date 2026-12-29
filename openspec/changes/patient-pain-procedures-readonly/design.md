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
- Add `List<FhirProcedureSummary> fetchProcedures(String fhirPatientId, FhirCallContext callContext)` calling `GET /Procedure?patient={id}` via `FhirClientFactory`.
- Map `id`, `status`, `code.text` / `coding.display`, `performedDateTime` or `performedPeriod.start`, first performer reference/display, `location` reference/display, and `bodySite` text into immutable `FhirProcedureSummary`.
- Ignore `OperationOutcome` bundle entries via `BundleUtil.toListOfResourcesOfType(...)`; map HTTP `401` to `FhirUnauthorizedException`.

### 2. Default Classification Rules (`spine.outpatient.pain.procedures.*`)
- **Inclusions (`keywords`):** `Epidural`, `ESI`, `TFESI`, `Medial Branch Block`, `Radiofrequency Ablation`, `RFA`, `Facet`, `Trigger Point`, `Discogram`, `Nerve Block`, `Spine Injection`, `Caudal`, `Sacroiliac Injection`, `SI Joint Injection`.
- **Higher-precedence exclusions (`exclusions`):** `Colonoscopy`, `Appendectomy`, `Electrocardiogram`, `ECG`, `EKG`, `Physical Therapy`, `PT`, `Cataract`.
- Reuse `FhirTermMatcher` for word-boundary matching on short tokens (`ESI`, `RFA`, `PT`, `ECG`, `EKG`).

### 3. Enrichment & Sorting (`PainProcedureService`)
- Filter to eligible statuses (default: `completed`; finalized in Open Decisions below).
- Run `Practitioner` / `Location` enrichment concurrently via `FhirAppointmentLoader` / `FhirCallScope` only when FHIR references are present on matched procedures and display text is absent (optional lightweight pass to keep calls minimal).
- Sort reverse-chronologically by `performedAt` (nulls last), then deterministic FHIR ID.

### 4. Demo Fixtures
- Keep `mock-proc-elena-esi` (`-90d`) and `mock-proc-elena-colonoscopy` (`-180d`) untouched; add `mock-proc-elena-mbb` (`Diagnostic L4–L5 Medial Branch Block`, `-45d`) with performer `Dr. Priya Nair, MD` so Elena displays 2 matched procedures newest-first.

## Risks / Trade-offs

- **Epic tenants returning broad surgical history on `GET /Procedure?patient={id}`:** Mitigated by strict `PainProcedureClassifier` inclusions + exclusions and reverse-chronological ordering.
- **Unparsed `performedString` / `performedPeriod` variants in Epic R4:** Handle `performedDateTime`, `performedPeriod.start`, and leave `performedAt` nullable gracefully.

## Open Decisions to Refine Before Apply

1. **Procedure lookback cutoff (Default: all-time / no date cutoff):** Spinal injections from 1–2+ years ago remain clinically relevant to surgeons, unlike PT sessions. Confirm whether to keep all-time or add a configurable `lookback-days` filter.
2. **Procedure status filter (Default: `completed` only):** Confirm whether to include `in-progress` or omit `entered-in-error` / `not-done` / `preparation`.
3. **Summary card integration (Default: defer until Change 5/6):** Confirm whether `#pain-management-summary` should stay visits-only during Change 2 or begin fetching/showing Epic procedure counts.
