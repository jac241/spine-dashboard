# Tasks

## 1. Schema Approval Gate & Migration

- [ ] 1.1 **Schema Approval Gate:** Present proposed `V9__create_pain_management_epic_medication_ratings.sql` DDL and column/constraint/index justifications to the user and record explicit approval before creating any migration file.
- [ ] 1.2 Create `src/main/resources/db/migration/V9__create_pain_management_epic_medication_ratings.sql` (never editing `V1`–`V8`), add `PainManagementEpicMedicationRatingEntity` and `PainManagementEpicMedicationRatingRepository` with Javadoc provenance/preconditions, and verify unique constraint and row auditing via a Testcontainers PostgreSQL repository test.

## 2. Auditing & Service Rating Upserts

- [ ] 2.1 Add `PAIN_MANAGEMENT_MEDICATION_RATED` to `AuditEventType` and allowlist `fhirMedicationRequestId` in `AuditService`; verify `sideEffectsNotes` is stripped in `AuditServiceTest`.
- [ ] 2.2 Implement `PainMedicationRatingInput`, FHIR ID syntax check, and ownership-verified Epic/manual rating upsert methods in `PainMedicationService` (merging saved ratings onto medication cards while never computing holds); verify via `PainMedicationServiceTest`.

## 3. Rating Controller, Templates & Verification

- [ ] 3.1 Add `PatientPainMedicationRatingsController` (`PUT .../epic-medications/{fhirMedicationRequestId}/rating` and `PUT .../medications/{medicationId}/rating`) returning the single updated card + `toastOob`, `422` on invalid values, or `404` on missing/foreign IDs; verify in `PatientPainManagementRequestTest`.
- [ ] 3.2 Extract `medicationCard.jte`, add dirty-state explicit `Save` / `Cancel` rating controls with `hx-disabled-elt` and `buttonSpinner` wired in `/js/pain-management.js` (zero inline scripts/`on*` handlers), and verify via Jsoup in `PatientPainManagementRequestTest`.
- [ ] 3.3 Run `./mvnw spotless:apply && ./mvnw verify` and verify clean build, JTE precompile, NullAway, Spotless, ArchUnit, Testcontainers PostgreSQL tests, and Javadoc doclint.

## Workflow follow-up

- Archive the change after implementation passes review and verification.
