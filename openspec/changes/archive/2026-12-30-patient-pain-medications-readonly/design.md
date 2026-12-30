# Design

## Context

Depends on `patient-pain-procedures-readonly` (Change 2; merged on `main`). `EpicOAuth2Config.PHASE_1_READ_ONLY_SCOPES` already authorizes `patient/MedicationRequest.read` (and does **not** authorize `patient/Medication.read`). Per Epic's R4 `MedicationRequest.Search (Signed Medication Order)` specification (`api:997`):
- `inpatient` = orders administered during a hospital admission.
- `outpatient` = clinic-administered medications (CAMs).
- `community` = prescriptions (including Epic Hyperspace "Ambulatory" home prescriptions and patient-reported/historical home medications).
- `discharge` = prescriptions placed at discharge from an admission.

Follow the trusted-FHIR-server boundary, built-in HAPI pagination, and FHIR R4 mapping conventions codified in `AGENTS.md`. Change 7 (`patient-pain-manual-medications`) is intentionally left untouched until revisited separately.

## Goals / Non-Goals

**Goals:**
- Isolate Epic active `community`/`discharge` `MedicationRequest` reads inside `#pain-medications` with complete pagination and FHIR R4 mapping fidelity.
- Preserve clinical safety invariants: strictly informational active patient medications, never generating hold guidance from `MedicationRequest` or surfacing FHIR `on-hold` / `inpatient` / CAM orders.
- Keep all read-only Pain Management sections honest with zero fabricated relief ratings, and remove the last `Coming Soon` placeholder from `shell.jte`.

**Non-Goals:**
- Displaying non-active (`completed`, `stopped`, `on-hold`, `cancelled`, `draft`, `entered-in-error`), `inpatient`, or clinic-administered `outpatient` orders.
- Manual `"Add Med"` logging (Change 7 — left untouched for now).
- Patient relief rating persistence on Epic `MedicationRequest` records (Change 8).
- Anticoagulant/medication hold computation (Pre-Op phase requires clinician-verified plans).
- Follow-up `GET /Medication/{id}` reads (`patient/Medication.read` is not in `PHASE_1_READ_ONLY_SCOPES`) or `GET /Practitioner/{id}` enrichment for `requester`.
- Name-based collapsing of duplicate/renewal `MedicationRequest` orders (1:1 rows preserve dose history and clean `fhir_medication_request_id` linkage for Change 8).

## Decisions

### 1. Gateway Extension: `FhirOutpatientGateway.fetchMedicationRequests`
- Add `List<FhirMedicationRequestSummary> fetchMedicationRequests(String fhirPatientId, FhirCallContext callContext)` querying:
  `GET /MedicationRequest?patient={id}&status=active&category=community,discharge`
  via `FhirClientFactory` (using `TokenClientParam("status").exactly().code("active")` and `TokenClientParam("category").exactly().codes("community", "discharge")`).
- **Pagination**: Reuse `HapiFhirOutpatientGateway.fetchAllPages(client, firstPage, MedicationRequest.class)` (`client.loadPage().next(current).execute()`, bounded 20-page cap, `next`-link cycle guard, `match`-only entry filtering skipping `include`/`outcome`, resource-ID deduplication, and fail-closed `FhirDataUnavailableException` on `null` pages or blank `next.url`).
- **Extension-only primitive null-safety**: Null-check `request.getStatus()` and `request.getIntent()` directly (never rely solely on `hasStatus()` / `hasIntent()`). Read `request.getDoNotPerformElement()` boxed boolean value safely (`!= null && Boolean.TRUE.equals(el.getValue())`) so extension-only `_doNotPerform` evaluates to `false` while explicit `doNotPerform=true` is captured.
- **Partial & date-only `authoredOn`**: Reuse `dateTimeToInstant(request.getAuthoredOnElement(), outpatientProperties.clinicTimezone())` instead of `getAuthoredOn()` so `YEAR`/`MONTH` precision omits the date rather than fabricating a calendar day, and `DAY` precision anchors at noon in `clinicTimezone`.
- **Classification labels vs. patient-facing display**: Store `medicationLabels` (for `PainMedicationClassifier`: `text` + coding displays/codes + `medicationReference.display` + contained `Medication.code` labels) separately from `medicationDisplay` (one preferred human-readable label containing at least one letter: `medicationCodeableConcept.text`, else first readable `coding.display`, else readable `medicationReference.display`, else readable contained `Medication.code` display — skipping numeric-only RxNorm/NDC values).
- **Required in-memory `#contained` `Medication` lookup**: When `medicationReference.reference` starts with `#`, resolve the matching `Medication` inside `request.getContained()` in memory and combine its `code` labels/display with `medicationReference.display`. Do **not** issue follow-up `GET /Medication/{id}` reads because `patient/Medication.read` is not in `EpicOAuth2Config.PHASE_1_READ_ONLY_SCOPES`.
- **Categories**: Map `request.getCategory()` coding codes (normalized lowercase), falling back per concept to coding displays and then `category.text` when coding codes are absent, so text-only `{"text":"Inpatient"}` or display-only categories are preserved for defensive filtering while genuinely absent categories stay empty.
- **Dosage instruction**: Map the first non-blank `dosageInstruction.patientInstruction` (Epic's patient-facing sig), falling back to the first non-blank `dosageInstruction.text`, preserved verbatim as written by the prescriber (never rewritten by the app).
- **Requester**: Keep `requester` strictly inline `requester.display` (zero extra `Practitioner` reads; Care Everywhere safe; gracefully `null` when `requester` carries a Data Absent Reason extension).
- **Exceptions & Javadoc**: Map HTTP `401` to `FhirUnauthorizedException` and document all propagated HAPI exceptions (`BaseServerResponseException`, `FhirClientConnectionException` including malformed JSON on HTTP 200, `NonFhirResponseException`, `FhirDataUnavailableException`, and `FhirUnauthorizedException`) on `FhirOutpatientGateway.fetchMedicationRequests`.

### 2. Default Classification Rules (`spine.outpatient.pain.medications.*`) & Properties Binding
- **Inclusions (`keywords`, 49 generic + spine brand aliases including Schedule II opioids for chronic spine pain patients):**
  `Gabapentin`, `Neurontin`, `Pregabalin`, `Lyrica`, `Duloxetine`, `Cymbalta`, `Meloxicam`, `Mobic`, `Ibuprofen`, `Advil`, `Motrin`, `Naproxen`, `Aleve`, `Celecoxib`, `Celebrex`, `Diclofenac`, `Voltaren`, `Ketorolac`, `Toradol`, `Methylprednisolone`, `Medrol`, `Prednisone`, `Dexamethasone`, `Cyclobenzaprine`, `Flexeril`, `Tizanidine`, `Zanaflex`, `Methocarbamol`, `Robaxin`, `Baclofen`, `Acetaminophen`, `Tylenol`, `Tramadol`, `Lidocaine`, `Oxycodone`, `OxyContin`, `Percocet`, `Hydrocodone`, `Norco`, `Vicodin`, `Hydromorphone`, `Dilaudid`, `Morphine`, `MS Contin`, `Fentanyl`, `Methadone`, `Tapentadol`, `Nucynta`, `Oxymorphone`.
- **Higher-precedence exclusions (`exclusions`, 22 terms blocking anticoagulants/antiplatelets, aspirin combos, and maintenance noise):**
  `Apixaban`, `Eliquis`, `Warfarin`, `Coumadin`, `Rivaroxaban`, `Xarelto`, `Dabigatran`, `Pradaxa`, `Enoxaparin`, `Lovenox`, `Clopidogrel`, `Plavix`, `Ticagrelor`, `Brilinta`, `Prasugrel`, `Effient`, `Heparin`, `Aspirin`, `Atorvastatin`, `Lisinopril`, `Metformin`, `Cetirizine`.
- Matches via `FhirTermMatcher` (case-insensitive substring / boundary handling for short tokens). Never auto-compute hold/pre-op discontinuation text from `MedicationRequest` (existing prescriber-written `dosageInstruction` text is displayed verbatim).
- **Spring constructor binding**: Adding `Medications` turns `PainManagementProperties` into a 5-arg canonical record. Keep `@org.springframework.boot.context.properties.bind.ConstructorBinding` on the canonical compact constructor and preserve the existing 3-arg and 4-arg convenience constructors.

### 3. Defensive Filtering, 1:1 Fidelity & Sorting (`PainMedicationService`)
- **Status**: Defensive `"active".equalsIgnoreCase(med.status())` check (rejecting `completed`, `stopped`, `on-hold`, `cancelled`, `draft`, `entered-in-error`, and `unknown` even if returned unexpectedly).
- **Negation (`doNotPerform`)**: Defensive `!med.doNotPerform()` check rejecting active orders explicitly marked `doNotPerform=true`.
- **Category**: Defensive check allowing `community`, `discharge`, or empty/absent category list (rejecting `inpatient`-only or `outpatient`-only records, including text-only and display-only labels).
- **Intent**: Do **not** restrict `intent` to `order` only — Epic uses `plan` for patient-reported/historical home medications. Exclude only `proposal` and `option`, accepting `order`, order sub-intents, `plan`, and absent/blank intent.
- **1:1 `MedicationRequest` rows**: Do **not** collapse duplicate drug names across renewals or dose changes; preserve each matched `MedicationRequest` row so dose history and `fhir_medication_request_id` linkage for Change 8 stay exact.
- **Sorting**: Sort by `authoredOn` descending (nulls last), then deterministic FHIR ID.

### 4. Demo Fixtures (`DemoFhirSeedBundleBuilder`)
- Tag **all** seeded `MedicationRequest` resources with `category=community` (`http://terminology.hl7.org/CodeSystem/medicationrequest-category`).
- Add an overloaded `medication(...)` helper supporting status, `category=community`, `Clock`-relative `authoredOn`, `dosageInstruction` (`patientInstruction`/`text`), and `requester` display.
- **`Elena Vance` (`mock-elena-vance`)**:
  - Keep `mock-med-elena-gabapentin` (`Gabapentin 300 mg oral capsule`, `active`, `category=community`) and enrich with `Clock`-relative `authoredOn`, dosage instruction, and `requester` display.
  - Add `mock-med-elena-meloxicam` (`Meloxicam 15 mg oral tablet`, `active`, `category=community`) with `Clock`-relative `authoredOn`, dosage instruction, and `requester` display so Elena renders 2 visible active pain medication cards sorted newest-first.
  - Add `mock-med-elena-methylprednisolone` (`Methylprednisolone Dosepak`, `completed`, `category=community`) and `mock-med-elena-cyclobenzaprine` (`Cyclobenzaprine 5 mg oral tablet`, `stopped`, `category=community`) with `Clock`-relative `authoredOn`, dosage instruction, and `requester` display as non-active status-filter noise.
  - Preserve `mock-med-elena-apixaban` and `mock-med-elena-atorvastatin` (now tagged `category=community`) as excluded non-pain noise.
- **`Maya Brooks` (`mock-maya-brooks`)**: Replace `mock-med-maya-ibuprofen` with `mock-med-maya-vitamind` (`Vitamin D3 1000 IU oral capsule`, `active`, `category=community`) alongside `mock-med-maya-cetirizine` (`category=community`) so `Maya Brooks` demonstrates the `#pain-medications` empty state in live stakeholder demos.
- **`Jordan Ellis` & `Robert Chen`**: Keep existing medication IDs/names/statuses intact, tagged `category=community`.

### 5. Section Heading, Card Layout & Shell `Coming Soon` Removal
- **Section heading (`medications.jte`)**: **`Active Pain Medications`** (with count badge when `> 1`). Empty state copy: `"No active pain medications synced from Epic"`.
- **Card layout (`medications.jte`)**: Render medication title, verbatim prescriber `dosageInstruction` (when present), and a compact secondary metadata row for `authoredOn` date (`tabular-nums`, when present) and prescriber (`requesterDisplay`, when present). Render **no `Epic Synced` badge**, **no `Active` pill**, zero fabricated relief pills, zero clickable rating controls, and zero app-computed hold guidance.
- **Shell (`shell.jte`)**: Insert `#pain-medications` (`hx-get="/patient/pain-management/medications"`, `hx-trigger="load"`) after `#pain-procedures` and above the single page-level `<noscript>` notice, and remove `<section data-pain-coming-soon-section>` entirely.

## Risks / Trade-offs

- **Keyword matching misses rare brand names or combination formulations in Epic:** Mitigated by 49 generic/brand defaults (including Schedule II opioids) and `application.properties` configurability.
- **Displaying prescriber-authored `dosageInstruction` verbatim:** Intentional stakeholder choice so clinical instructions written by the prescriber are never silently stripped or rewritten; the app still never auto-computes medication holds from `MedicationRequest`.
- **`MedicationRequest` using `medicationReference` without `medicationCodeableConcept`:** Handled via in-memory `#contained` `Medication` lookup plus `medicationReference.display` without requiring `patient/Medication.read`.
- **Epic patient-reported medications using `intent=plan`:** Handled by excluding only `proposal` and `option` rather than requiring `intent=order`.

## Resolved Decisions

1. **Category scope:** `community` (Ambulatory prescriptions & patient-reported home meds) and `discharge` only — filtered both on the FHIR query (`category=community,discharge`) and defensively in `PainMedicationService` (excluding `inpatient` and clinic-administered `outpatient` CAMs, including text-only and display-only category labels).
2. **Status & negation scope:** Strictly `active` and non-negated (`doNotPerform != true`) — queried via `status=active` and enforced defensively in `PainMedicationService`.
3. **Deduplication:** 1:1 `MedicationRequest` rows with no drug-name collapsing (preserves dose history and Change 8 linkage).
4. **Keywords & exclusions:** 49 generic/brand aliases (including 15 Schedule II opioid terms for chronic spine pain patients) and 22 exclusions (adding `Aspirin` and remaining anticoagulants/antiplatelets).
5. **Card metadata & badges:** Title (skipping numeric-only identifiers), verbatim prescriber dosage instruction (`patientInstruction` → `text`), `authoredOn` date (`tabular-nums`), and `requesterDisplay` when present — **no `Epic Synced` badge** and **no `Active` pill**.
6. **Demo personas:** Elena Vance shows 2 active pain meds + 2 non-active noise + 2 excluded non-pain meds; Maya Brooks swaps `Ibuprofen` for `Vitamin D3 1000 IU` for live empty-state coverage; all seeded meds carry `category=community`.
7. **`#contained` `Medication` resolution:** Required in-memory lookup when `medicationReference.reference` starts with `#` (zero outbound `GET /Medication/{id}` reads).
8. **Downstream Change 7 scope:** Left untouched until revisited separately.
