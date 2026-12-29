# Spec Delta

## MODIFIED Requirements

### Requirement: Configurable Outpatient Physical Therapy Classification and Exclusions
The system SHALL classify PT appointments and active referrals using configurable OR-match lists (`spine.outpatient.pt.classification.*`) matching all outpatient PT without requiring `"Spine"`, including exact ID overrides. Higher-precedence exclusions (`Occupational Therapy`, `OT`, `Physical Medicine`, `PM&R`, `PMR`, `Physiatry`, word-boundary matched when length `<= 3`) SHALL reject non-PT rehab or physiatry records.

#### Scenario: Generic outpatient Physical Therapy matches without a Spine keyword
- **WHEN** an appointment or referral mentions `"Physical Therapy"`, `"PT"`, or `"Moss-Magee"` without the word `"Spine"` and hits no PT exclusion
- **THEN** it is classified as Physical Therapy while remaining excluded from Spine Visits

#### Scenario: Higher-precedence PT exclusions reject Occupational Therapy and PM&R
- **WHEN** an appointment or referral matches `"Occupational Therapy"`, `"OT"`, `"Physical Medicine"`, `"PM&R"`, `"PMR"`, or `"Physiatry"` even alongside a PT keyword
- **THEN** it is excluded from Physical Therapy results
- **WHEN** a location or description contains words such as `"Total"` or `"Other"`
- **THEN** word-boundary matching for `"OT"` does not falsely exclude it
