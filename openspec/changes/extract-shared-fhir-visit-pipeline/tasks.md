# Tasks

## 1. Shared Classification Engine

- [ ] 1.1 Add `FhirVisitClassificationRules` and `FhirVisitClassifier` (with `MatchOptions` preserving `includeRoleTitlesInSpecialty` and `includeAppointmentTypeInServiceType`) under `edu.jefferson.spine.fhir` with complete Javadoc provenance/`@throws`/preconditions, and verify unit tests (`FhirVisitClassifierTest`) cover exact ID overrides, word-boundary short tokens (`PT`, `OT`, `PM&R`), higher-precedence exclusions, referral matching, telehealth detection, and both `MatchOptions` modes.
- [ ] 1.2 Add `toRules()` on `OutpatientProperties.Classification` and `PhysicalTherapyProperties.Classification` without changing property prefixes or keys, refactor `SpineVisitClassifier` (`MatchOptions(false, false)`) and `PhysicalTherapyVisitClassifier` (`MatchOptions(true, true)`) to thin delegates, and verify existing `SpineVisitClassifierTest` and `PhysicalTherapyVisitClassifierTest` pass unchanged.

## 2. Shared Upcoming-Visit & Conditional-Referral Pipeline

- [ ] 2.1 Extract the shared Stage 2/3 enrichment and visit/referral resolution helper (plus pure DTOs for resolved upcoming visit and active referral) in `edu.jefferson.spine.fhir` with complete Javadoc provenance/`@throws`/preconditions, and verify unit tests cover deduplicated practitioner reads, Stage 3 location re-filtering, skipping `ServiceRequest` when upcoming visits exist, `401` propagation, and non-`401` failure wrapping.
- [ ] 2.2 Refactor `OutpatientCareService` to reuse the shared Stage 2/3 enrichment and visit/referral mapping helper (keeping its concurrent `appointment` + `surgery` Stage 1 fork explicit), and verify `OutpatientCareServiceTest` passes unchanged.

## 3. Shared Upcoming Visit Card JTE Partial

- [ ] 3.1 Create `src/main/jte/patient/components/upcomingVisitCard.jte` (supporting configurable `data-*` card marker, `font-label` + `tabular-nums`, telehealth badge, plain-text address, phone link, `Open in Maps`, and `MyChart PreCheck-In` with zero inline scripts or `on*` handlers), update `src/main/jte/patient/spineVisits/list.jte` and the upcoming branch of `src/main/jte/patient/physicalTherapy/sessionCard.jte` to render through it, and verify `PatientOutpatientRequestTest` and `PatientPhysicalTherapyRequestTest` pass unchanged.

## 4. Full Verification

- [ ] 4.1 Run `./mvnw spotless:apply && ./mvnw verify` and verify clean frontend build, JTE precompilation, Error Prone + NullAway (`JSpecifyMode=true`), Spotless check, ArchUnit (`ArchitectureRulesTest`), all tests against Testcontainers PostgreSQL, and zero-error `maven-javadoc-plugin` doclint.

## Workflow follow-up

- Archive the change after implementation passes review and verification.
