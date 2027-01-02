# Clinical and Product Assumptions

Living register of demo assumptions, rationale, and open questions to confirm with Jefferson spine surgeons, Pain Management/PM&R clinicians, Epic analysts, and IT/security teams before any production deployment. Update this document as new OpenSpec changes are refined.

## Interventional Pain Procedures

| Assumption | Rationale | Open Question for Production |
| --- | --- | --- |
| Procedure date window is `[1990-01-01, today]` in the configured clinic timezone (`America/New_York`). | Matches Epic's all-time `Procedure` lookback while preventing typo years and future-dated completed injections. | Confirm whether pre-1990 historical surgical/injection dates ever need to be captured or if a narrower recall window is preferable. |
| Relief duration supports three modes: `Still active`, `Wore off after [N] [Days\|Weeks\|Months]`, and `Not sure`. Bounds are `DAYS 1..365`, `WEEKS 1..104`, `MONTHS 1..120`. | Captures waning duration trends across serial injections without forcing guesses on older procedures or rejecting rounded patient estimates. | Confirm whether surgeons want elapsed-time warnings (e.g., entering "6 months" for a procedure 2 weeks ago) or strict rejection. Currently mild rounding is intentionally not rejected. |
| `NO_RELIEF` disables and clears duration fields on both client and server (`(false, null, null)`). | Prevents contradictory records (e.g., "No Relief — Still active"). | Confirm whether patients ever distinguish "no immediate relief" from "no long-term relief" after diagnostic medial branch blocks (e.g., local anesthetic phase vs. steroid phase). |
| `PainProcedureType` uses 9 closed options (ESI/TFESI, Medial Branch Block, RFA, Facet Joint Injection, Sacroiliac Joint Injection, MILD, Intracept, Trigger Point/Other, Unsure). | Covers common outpatient interventional spine procedures and allows evolving enum strings in PostgreSQL without rigid `IN (...)` DB `CHECK` constraints. | Review list with Jefferson spine/pain faculty (e.g., add spinal cord stimulator trial/implant, caudal ESI separately, or kyphoplasty/vertebroplasty?). |
| Default Epic `Procedure` keywords include `"Sacroiliac Joint Injection"`, `"Minimally Invasive Lumbar Decompression"`, `"MILD Procedure"`, `"Intracept"`, and `"Basivertebral Nerve Ablation"`, intentionally excluding bare `"MILD"`. | Captures newer interventional procedures while avoiding false positives such as `"Mild sedation for screening"`. | Validate against actual Jefferson Epic `Procedure.code` CPT/SNOMED/EAP descriptions and local exclusion rules (e.g., non-spine nerve blocks). |
| Spinal level(s) uses optional free-text (`VARCHAR(64)`) enhanced with comma-tokenized multi-level autocomplete and quick-pick chips (`L4–L5`, `L5–S1`, `L3–L4`, `C5–C6`, `C6–C7`, `Lower back`, `Neck`). | Supports multi-level injections and Intracept vertebral bodies (`L3`–`S1`) plus plain-English regions without blocking patients who only know "lower back". | Confirm whether Jefferson prefers structured coded multi-select values for surgeon analytics or free-text + curated suggestions. |
| `relief_still_active` is stored directly on `pain_management_manual_procedures` in `V6` without `current_status` or `patient_notes`. | Keeps manual procedure logging scoped ahead of procedure ratings (`V7`). | Reconcile `relief_still_active` and `NO_RELIEF` cleanly with `V7`'s `current_status` column during Change 6 refinement. |

## Pain Management Visits & Medications

| Assumption | Rationale | Open Question for Production |
| --- | --- | --- |
| Outside pain visits allow `[today - 730 days, today + 365 days]` with read-time upcoming/past classification in `clinicTimezone` (timeless same-day visits count as upcoming). | Avoids stale stored `visit_timing` flags drifting across midnight or timezone changes. | Confirm clinic timezone policy if Jefferson operates multi-timezone sites or telehealth patients abroad. |
| Raw `"Anesthesiology"` is excluded from default Pain Management visit classification rules. | Prevents surgical anesthesia and Pre-Admission Testing (PAT) appointments from falsely appearing as Pain Clinic visits. | Map exact Jefferson Epic `Location`/department IDs and `SER`/`DEP` specialty codes for production. |
| Default Pain medication classification includes Schedule II opioids alongside non-opioid pharmacotherapy, and excludes anticoagulants, antiplatelets, and aspirin. | Gives surgeons visibility into chronic pain regimens without inferring surgical hold rules. | Confirm whether Jefferson wants OTC medications tracked separately and verify exact Epic `MedicationRequest` category/status filters. **Clinical safety invariant:** never auto-compute anticoagulant/medication holds solely from FHIR `MedicationRequest` records; Pre-Op holds require a clinician-verified plan. |

## Physical Therapy & Patient-Entered Provenance

| Assumption | Rationale | Open Question for Production |
| --- | --- | --- |
| Patient-entered records across Pain Procedures, Pain Visits (including `#pain-management-summary`), and Physical Therapy display the plain-English badge **`Entered by you`**. | Makes chart provenance clear to patients without internal jargon (`Outside Log`, `Manual`, `Manual Entry`). | Confirm stakeholder copy preference during Jefferson patient-advisory/usability review (e.g., whether clinicians viewing a shared chart should see `Patient-reported` instead). |
| Physical Therapy completed history and location autocomplete use a 180-day lookback (`spine.outpatient.pt.lookback-days`). | Keeps PT progress tracking focused on recent pre-surgical conservative therapy. | Confirm Jefferson/payer conservative-care window expectations (e.g., 6 weeks vs. 6 months vs. 12 months). |

## Auditing, Privacy & Demo Mode

| Assumption | Rationale | Open Question for Production |
| --- | --- | --- |
| `audit_events.details` allowlists only opaque IDs and coarse non-PHI codes (for manual procedures: `procedureId`, `procedureSource`, `reliefLevel`), dropping procedure type, spinal level, laterality, clinic, performer, and duration. | Prevents accidental PHI or free-text leakage into append-only audit logs while keeping workflow traceability. | Confirm Jefferson Compliance/Security audit retention, SIEM forwarding, and exact minimum necessary metadata requirements. |
| Manual procedures, visits, and ratings are **unseeded** in Demo Mode on startup while persisting live mutations in PostgreSQL. | Avoids presenting fabricated patient-reported relief data as pre-existing clinical history during demos. | Confirm whether specific demo personas should start with curated sample manual entries only when explicitly labeled for a walkthrough script. |
