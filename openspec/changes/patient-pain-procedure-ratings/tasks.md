# Tasks

## 1. Schema Approval Gate & Migration

- [ ] 1.1 **Schema Approval Gate:** Present proposed `V7__create_pain_management_epic_procedure_ratings.sql` DDL (including forward `ALTER TABLE` on `pain_management_manual_procedures`) to the user and record explicit approval before creating any migration file.
- [ ] 1.2 Create `src/main/resources/db/migration/V7__create_pain_management_epic_procedure_ratings.sql` (never editing `V1`–`V6`), add `PainManagementEpicProcedureRatingEntity`, `PainManagementEpicProcedureRatingRepository`, and map `currentStatus` on `PainManagementManualProcedureEntity`; verify unique/check constraints and row auditing via a Testcontainers PostgreSQL repository test.

## 2. Auditing & Service Rating Upserts

- [ ] 2.1 Add `PAIN_MANAGEMENT_PROCEDURE_RATED` to `AuditEventType` and allowlist `fhirProcedureId` and `currentStatus` in `AuditService`; verify `patientNotes` is stripped in `AuditServiceTest`.
- [ ] 2.2 Implement `PainProcedureCurrentStatus`, `PainProcedureRatingInput`, FHIR ID syntax check, and ownership-verified Epic/manual rating upsert methods in `PainProcedureService` (merging saved ratings onto procedure cards); verify via `PainProcedureServiceTest`.

## 3. Rating Controller, Templates & Verification

- [ ] 3.1 Add `PatientPainProcedureRatingsController` (`PUT .../epic-procedures/{fhirProcedureId}/rating` and `PUT .../procedures/{procedureId}/rating`) returning the single updated card + `toastOob`, `422` on invalid values, or `404` on missing/foreign IDs; verify in `PatientPainManagementRequestTest`.
- [ ] 3.2 Extract `procedureCard.jte`, add dirty-state explicit `Save` / `Cancel` rating controls with `hx-disabled-elt` and `buttonSpinner` wired in `/js/pain-management.js` (zero inline scripts/`on*` handlers), and verify via Jsoup in `PatientPainManagementRequestTest`.
- [ ] 3.3 Run `./mvnw spotless:apply && ./mvnw verify` and verify clean build, JTE precompile, NullAway, Spotless, ArchUnit, Testcontainers PostgreSQL tests, and Javadoc doclint.

## Workflow follow-up

- Archive the change after implementation passes review and verification.
