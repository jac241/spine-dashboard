# Design

## Context

Depends on `patient-pain-procedures-readonly` (Change 2; can technically branch off Change 1 independently, ordered sequentially for clean review). `EpicOAuth2Config.PHASE_1_READ_ONLY_SCOPES` already authorizes `patient/MedicationRequest.read`. `DemoFhirSeedBundleBuilder` already seeds `Gabapentin`, `Apixaban` (anticoagulant chart-realism noise), `Atorvastatin`, `Naproxen`, `Lisinopril`, `Clopidogrel`, `Metformin`, `Ibuprofen`, and `Cetirizine`.

## Goals / Non-Goals

**Goals:**
- Isolate Epic `MedicationRequest` reads inside `#pain-medications`.
- Preserve clinical safety invariants: strictly informational patient history, never generating hold guidance from `MedicationRequest`.
- Keep all read-only Pain Management sections honest with zero fabricated relief ratings.

**Non-Goals:**
- Manual `"Add Med"` logging (Change 7).
- Patient relief rating persistence on Epic `MedicationRequest` records (Change 8).
- Anticoagulant/medication hold computation (Pre-Op phase requires clinician-verified plans).

## Decisions

### 1. Gateway Extension: `FhirOutpatientGateway.fetchMedicationRequests`
- Add `List<FhirMedicationRequestSummary> fetchMedicationRequests(String fhirPatientId, FhirCallContext callContext)` calling `GET /MedicationRequest?patient={id}` via `FhirClientFactory`.
- Map `id`, `status`, `intent`, `medicationCodeableConcept.text` / `coding.display`, first `dosageInstruction.text` (if present), `authoredOn`, and `requester.display` (if present).
- Ignore `OperationOutcome` bundle entries; map HTTP `401` to `FhirUnauthorizedException`.

### 2. Default Classification Rules (`spine.outpatient.pain.medications.*`)
- **Inclusions (`keywords`):** `Gabapentin`, `Pregabalin`, `Duloxetine`, `Meloxicam`, `Ibuprofen`, `Naproxen`, `Celecoxib`, `Diclofenac`, `Methylprednisolone`, `Prednisone`, `Dexamethasone`, `Cyclobenzaprine`, `Tizanidine`, `Methocarbamol`, `Baclofen`, `Acetaminophen`, `Tramadol`, `Lidocaine`.
- **Higher-precedence exclusions (`exclusions`):** `Apixaban`, `Eliquis`, `Warfarin`, `Rivaroxaban`, `Xarelto`, `Clopidogrel`, `Plavix`, `Atorvastatin`, `Lisinopril`, `Metformin`, `Cetirizine`.
- Matches via `FhirTermMatcher` (case-insensitive substring / boundary handling). Note: never surface hold/pre-op discontinuation text anywhere.

### 3. Status Filtering & Sorting (`PainMedicationService`)
- Default statuses: `active`, `completed`, `stopped` (ignoring `cancelled`, `draft`, `entered-in-error`).
- Sort `active` first, then `authoredOn` descending (nulls last), then deterministic FHIR ID.

### 4. Demo Fixtures
- Keep `mock-med-elena-gabapentin`, `mock-med-elena-apixaban`, and `mock-med-elena-atorvastatin` untouched.
- Add `mock-med-elena-methylprednisolone` (`completed`), `mock-med-elena-meloxicam` (`stopped`), and `mock-med-elena-cyclobenzaprine` (`stopped`) to `Elena Vance`.

## Risks / Trade-offs

- **Keyword matching misses brand names or combination formulations in Epic:** Mitigated by keeping the keyword list configurable via `application.properties` and documenting RxNorm refinement below.
- **`MedicationRequest` containing `medicationReference` instead of `medicationCodeableConcept`:** Handle `medicationReference.display` as a fallback so display text is never lost.

## Open Decisions to Refine Before Apply

1. **Status inclusion (Default: `active`, `completed`, `stopped`):** Confirm whether patients should see past/stopped courses alongside active pain medications (recommended so surgeons see `"Medications Tried"`) or active-only.
2. **RxNorm code matching vs. text keywords (Default: configurable text keywords):** Confirm whether to add optional RxNorm coding allowlists alongside text keywords in Phase 1.
3. **"Show all Epic medications" toggle (Default: strictly filtered):** Confirm whether to stay strictly filtered to spine/pain medications or offer a secondary collapsed section for other Epic medications.
