# Spec Delta

## MODIFIED Requirements

### Requirement: Configurable Spine Visit, Surgery, and Referral Classification
The system SHALL classify clinic appointments, scheduled surgeries, and active referrals using configurable OR-match lists (`spine.outpatient.classification.*`) evaluated against location/department name or ID, `PractitionerRole.specialty`, `Appointment.specialty`, `Appointment.serviceType`, and practitioner ID/name (plus `ServiceRequest.code`, `category`, and `performer.display` for referrals). It SHALL apply a higher-precedence exclusion list (defaulting to `Physical Therapy`, `PT`, `Occupational Therapy`, `Pain Management`, `Pain Center`, `Anesthesiology`, `PM&R`, `PMR`, `Physical Medicine`, and `Physiatry`) uniformly across clinic visits, surgeries, and referrals so PT, Pain Management, and PM&R injection visits or referrals never appear as Spine Visits or spine surgeries. Sandbox/demo classification overrides SHALL be supported through explicit configuration properties or environment variables without any blind match-all switch.

#### Scenario: Higher-precedence PT and Pain exclusions prevent leakage
- **WHEN** an appointment or referral matches a spine keyword (e.g., `"Moss-Magee Spine PT"`, `"Spine Pain Management"`, or `"Jefferson Spine PM&R — Injection"`) while also matching an exclusion term (`"Physical Therapy"`, `"PT"`, `"Pain Management"`, `"PM&R"`, `"PMR"`, `"Physical Medicine"`, or `"Physiatry"`)
- **THEN** the classifier excludes the item from Spine Visits, spine surgeries, and active spine referrals

#### Scenario: Non-spine scheduled surgery is ignored by the status banner
- **WHEN** `Appointment?service-category=surgery` returns an upcoming cataract surgery that does not match the spine classification rules
- **THEN** the banner does not enter `Surgery Scheduled` and reflects only the patient's outpatient spine status

#### Scenario: Explicit sandbox overrides match test patient clinic appointments
- **WHEN** `spine.outpatient.classification.*` includes explicit sandbox department, location ID, specialty, or practitioner entries matching a test appointment
- **THEN** that appointment is classified as a Spine Visit without enabling a blind match-all flag

## ADDED Requirements

### Requirement: Live Pain Management Summary Slot on Patient Home
`GET /patient` and non-HTMX `GET /patient/spine-visits` SHALL render the live `#pain-management-summary` HTMX slot (`hx-get="/patient/pain-management/summary"`, `hx-trigger="load"`, calm `<noscript>` fallback linking to `/patient/pain-management`) below `#pt-summary`, removing the muted Pain Management placeholder card from `comingSoonCards.jte` while keeping **Symptom & Pain Mapper** muted.

#### Scenario: Patient home renders live Pain Management summary slot alongside Symptom Mapper Coming Soon card
- **WHEN** an authenticated patient loads `GET /patient` or non-HTMX `GET /patient/spine-visits`
- **THEN** the page includes `#pain-management-summary` wired to `hx-get="/patient/pain-management/summary"` (`hx-trigger="load"`), omits the muted Pain Management Coming Soon card, and retains only **Symptom & Pain Mapper** as a muted Coming Soon card
