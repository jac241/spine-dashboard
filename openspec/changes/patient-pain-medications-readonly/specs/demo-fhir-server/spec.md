# Spec Delta

## ADDED Requirements

### Requirement: Expanded Pain Management Medication Seed Fixtures
`DemoFhirSeedBundleBuilder` SHALL tag all seeded `MedicationRequest` resources with `category=community`, enrich `Elena Vance` with 2 active and 2 non-active pain medications with `Clock`-relative `authoredOn`, dosage instructions, and requester display while preserving `Apixaban` and `Atorvastatin`, and replace `Maya Brooks`'s `Ibuprofen` with `Vitamin D3 1000 IU` for empty-state demo coverage.

#### Scenario: Elena Vance exercises active, non-active, and excluded filtering while Maya Brooks exercises the empty state
- **WHEN** the seeded HAPI FHIR R4 demo bundle is evaluated by `PainMedicationService`
- **THEN** `Elena Vance` returns 2 matched active pain medications (`Gabapentin 300 mg oral capsule` and `Meloxicam 15 mg oral tablet`) sorted by descending `authoredOn` with dosage instructions, `authoredOn`, and prescriber display while filtering out `Methylprednisolone Dosepak` (`completed`), `Cyclobenzaprine 5 mg oral tablet` (`stopped`), `Apixaban (Eliquis) 5 mg oral tablet`, and `Atorvastatin 20 mg oral tablet`
- **AND** `Maya Brooks` carries `mock-med-maya-vitamind` (`Vitamin D3 1000 IU oral capsule`) and `mock-med-maya-cetirizine` (both `category=community`) and resolves to 0 matched active pain medications
