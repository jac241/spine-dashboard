# Spec Delta

## ADDED Requirements

### Requirement: Shared FHIR Visit Classification and Upcoming PT Card Contract
Outpatient Physical Therapy SHALL delegate appointment, referral, specialty-label, and telehealth classification to the shared `FhirVisitClassificationRules` and `FhirVisitClassifier` in `edu.jefferson.spine.fhir` (preserving `role.roles()` and `appointment.appointmentType()` inclusion matching and higher-precedence PT exclusions) and render upcoming PT visit cards through the shared `patient/components/upcomingVisitCard.jte` partial without altering routes, completed session cards, pagination, or manual logging behavior.

#### Scenario: Physical Therapy classification preserves exact inclusion and exclusion behavior
- **WHEN** `PhysicalTherapyVisitClassifier` evaluates PT appointments and active PT referrals through `FhirVisitClassifier`
- **THEN** matching results are identical to pre-refactor behavior (including `role.roles()` in specialty checks, `appointment.appointmentType()` in service-type checks, generic outpatient PT matching without `"Spine"`, and word-boundary exclusions for `OT` and `PM&R`)

#### Scenario: Upcoming PT visit card renders identically via shared JTE partial
- **WHEN** `GET /patient/physical-therapy/sessions` renders an upcoming PT appointment
- **THEN** the rendered HTML preserves the `data-pt-upcoming-card` marker and all existing address, Maps, telehealth, phone, and `MyChart PreCheck-In` conventions while completed PT session cards remain unchanged
