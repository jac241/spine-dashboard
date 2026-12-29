# Proposal

## Why

Spine Visits and Physical Therapy Visits currently duplicate ~230 lines of classification logic (`SpineVisitClassifier` and `PhysicalTherapyVisitClassifier`), duplicate the 9-field classification properties record (`OutpatientProperties.Classification` and `PhysicalTherapyProperties.Classification`), duplicate the 3-stage upcoming-visit + conditional-referral enrichment flow, and duplicate the upcoming clinic visit card markup across two JTE templates. Adding Pain Management Visits as a third specialty domain would triplicate all of that code before Pain Management even begins.

## What Changes

- Extract shared FHIR visit classification rules and matching engine (`FhirVisitClassificationRules` and `FhirVisitClassifier`) into `edu.jefferson.spine.fhir`, keeping `SpineVisitClassifier` and `PhysicalTherapyVisitClassifier` as thin typed delegates with zero behavioral drift (preserving exact differences in `role.roles()` and `appointment.appointmentType()` matching).
- Extract a shared 3-stage upcoming-visit and conditional-referral enrichment helper on `FhirAppointmentLoader` / `FhirAppointments` (fetch appointments -> deduplicated `Practitioner`/`PractitionerRole` -> `Location` enrichment + re-filter or conditional `ServiceRequest` referral fallback + resolved visit/referral fields) for reuse by `OutpatientCareService`, future `PainVisitService`, and shared pieces of `PhysicalTherapyService`.
- Extract a reusable JTE upcoming clinic visit card partial (`src/main/jte/patient/components/upcomingVisitCard.jte`) used by both `patient/spineVisits/list.jte` and `patient/physicalTherapy/sessionCard.jte` (and ready for Pain Visits in Change 1).
- Zero route changes, zero UI/copy changes, zero schema/Flyway migrations, and zero new Maven dependencies.

## Capabilities

### New Capabilities

_(none)_

### Modified Capabilities

- `patient-outpatient-view`: Preserve existing upcoming Spine Visits classification, concurrent 3-stage FHIR enrichment, telehealth detection, `MyChart PreCheck-In`, and clinic visit card rendering while delegating to shared `edu.jefferson.spine.fhir` classification/enrichment components and `upcomingVisitCard.jte`.
- `patient-physical-therapy`: Preserve existing outpatient Physical Therapy classification (including `role.roles()` and `appointment.appointmentType()` matching), higher-precedence exclusions, and upcoming PT card rendering while delegating to shared `edu.jefferson.spine.fhir` classification components and `upcomingVisitCard.jte`.

## Impact

- **FHIR shared layer (`edu.jefferson.spine.fhir`):** New `FhirVisitClassificationRules`, `FhirVisitClassifier`, and shared upcoming-visit/referral enrichment helper/DTOs on `FhirAppointmentLoader` / `FhirAppointments`.
- **Config (`edu.jefferson.spine.config`):** `OutpatientProperties.Classification` and `PhysicalTherapyProperties.Classification` convert cleanly or delegate to `FhirVisitClassificationRules` without changing any `application.properties` keys or environment variable names.
- **Domain services (`edu.jefferson.spine.outpatient`, `edu.jefferson.spine.physicaltherapy`):** `SpineVisitClassifier` and `PhysicalTherapyVisitClassifier` shrink to thin delegates; `OutpatientCareService` reuses the shared upcoming-visit/referral enrichment helper.
- **Templates (`src/main/jte/patient/`):** New `components/upcomingVisitCard.jte`; `spineVisits/list.jte` and `physicalTherapy/sessionCard.jte` (upcoming branch) render through it.
- **Verification:** Existing unit, WireMock, `MockMvcTester`/Jsoup, ArchUnit, NullAway, Spotless, and Javadoc doclint suites pass unchanged (`./mvnw verify`).
- **Preserved untouched:** All HTTP routes, `application.properties` key names, `src/main/resources/db/migration/*`, `tailwind.config.js`, `DESIGN.md`, `FEASIBILITY_AND_ARCHITECTURE.md`, and `screens/**`.
