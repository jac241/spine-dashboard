# Tasks

## 1. Schema Approval Gate & Migration

- [ ] 1.1 **Schema Approval Gate:** Present proposed `V6__create_pain_management_manual_procedures.sql` DDL and column/index justifications to the user and record explicit approval before creating any migration file.
- [ ] 1.2 Create `src/main/resources/db/migration/V6__create_pain_management_manual_procedures.sql` (never editing `V1`–`V5`), add `PainManagementManualProcedureEntity` and `PainManagementManualProcedureRepository` with Javadoc provenance/preconditions, and verify persistence, row auditing, and index via a Testcontainers PostgreSQL repository test.

## 2. Enums, Auditing & Service Merge

- [ ] 2.1 Add `PainProcedureType`, `SpinalLaterality`, `PainReliefDuration`, `PainReliefLevel`, `PainProcedureSource`, and audit events `PAIN_MANAGEMENT_PROCEDURE_LOGGED`/`UPDATED`/`DELETED` (allowlisting `procedureId`, `procedureSource`, `reliefLevel`); verify enum validation and non-PHI filtering in unit tests (`AuditServiceTest`).
- [ ] 2.2 Extend `PainProcedureService` with create/find/update/delete and newest-first merging with read-only Epic `Procedure` records; verify via `PainProcedureServiceTest`.

## 3. Controller, Templates & Verification

- [ ] 3.1 Extend `PatientPainProceduresController` with `POST /patient/pain-management/procedures`, `GET .../procedures/{procedureId}/edit`, `PATCH .../procedures/{procedureId}`, and `DELETE .../procedures/{procedureId}` (`200` + `toastOob`, `422`, `404`); verify security, CSRF, `422`, and `404` in `PatientPainManagementRequestTest`.
- [ ] 3.2 Add `procedureForm.jte`, update `procedures.jte`, `/js/pain-management.js`, and `messages.properties` (with `Cancel` button, `hx-disabled-elt`, `buttonSpinner`, two-step inline delete, zero inline scripts/`on*` handlers); verify via Jsoup in `PatientPainManagementRequestTest`.
- [ ] 3.3 Run `./mvnw spotless:apply && ./mvnw verify` and verify clean build, JTE precompile, NullAway, Spotless, ArchUnit, Testcontainers PostgreSQL tests, and Javadoc doclint.

## Workflow follow-up

- Archive the change after implementation passes review and verification.
