# Spec Delta

## ADDED Requirements

### Requirement: Shared FHIR Visit Classification and Upcoming Visit Card Contract
Outpatient Spine Visits SHALL delegate appointment, referral, specialty-label, and telehealth classification to the shared `FhirVisitClassificationRules` and `FhirVisitClassifier` in `edu.jefferson.spine.fhir` (with `role.roles()` and `appointment.appointmentType()` inclusion matching disabled to preserve exact existing Spine matching behavior), delegate its 3-stage upcoming-visit + conditional-referral enrichment pipeline to shared `FhirAppointmentLoader` / `FhirAppointments` helpers, and render upcoming visit cards through the shared `patient/components/upcomingVisitCard.jte` partial with zero externally observable change.

#### Scenario: Spine Visit classification preserves exact inclusion and exclusion behavior
- **WHEN** `SpineVisitClassifier` evaluates clinic appointments, scheduled surgeries, and active referrals through `FhirVisitClassifier`
- **THEN** matching results are identical to pre-refactor behavior (matching `role.specialties()` without expanding to `role.roles()`, matching `appointment.serviceTypes()` without expanding to `appointment.appointmentType()`, matching exact `locationIds`/`practitionerIds`, and giving exclusions higher precedence)

#### Scenario: Spine Visits card renders identically via shared JTE partial
- **WHEN** `GET /patient/spine-visits` renders an in-person or telehealth upcoming Spine Visit
- **THEN** the rendered HTML preserves clinician name, specialty, formatted date/time (`font-label` + `tabular-nums`), clinic name, plain-text street address, clickable phone link, visit summary, telehealth pill, `Open in Maps` link, and `MyChart PreCheck-In` behavior
