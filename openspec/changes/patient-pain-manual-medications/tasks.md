# Tasks

## 1. Schema Approval Gate & Migration

- [ ] 1.1 **Schema Approval Gate:** Present proposed `V8__create_pain_management_manual_medications.sql` DDL and column/index justifications to the user and record explicit approval before creating any migration file.
- [ ] 1.2 Create `src/main/resources/db/migration/V8__create_pain_management_manual_medications.sql` (never editing `V1`–`V7`), add `PainManagementManualMedicationEntity` and `PainManagementManualMedicationRepository` with Javadoc provenance/preconditions, and verify persistence, row auditing, and index via a Testcontainers PostgreSQL repository test.

## 2. Enums, Auditing & Service Merge

- [ ] 2.1 Add `PainMedicationStatus`, `PainMedicationSource`, and audit events `PAIN_MANAGEMENT_MEDICATION_LOGGED`/`UPDATED`/`DELETED` (allowlisting `medicationId`, `medicationSource`); verify enum validation and non-PHI filtering in `AuditServiceTest`.
- [ ] 2.2 Extend `PainMedicationService` with create/find/update/delete and merging with read-only Epic `MedicationRequest` records (preserving clinical safety — zero hold computation); verify via `PainMedicationServiceTest`.

## 3. Controller, Templates & Verification

- [ ] 3.1 Extend `PatientPainMedicationsController` with `POST /patient/pain-management/medications`, `GET .../medications/{medicationId}/edit`, `PATCH .../medications/{medicationId}`, and `DELETE .../medications/{medicationId}` (`200` + `toastOob`, `422`, `404`); verify security, CSRF, `422`, and `404` in `PatientPainManagementRequestTest`.
- [ ] 3.2 Add `medicationForm.jte`, update `medications.jte`, `/js/pain-management.js` (curated quick-pick autocomplete, dose chips + custom input, two-step inline delete), and `messages.properties` (with `Cancel`, `hx-disabled-elt`, `buttonSpinner`, zero inline scripts/`on*` handlers); verify via Jsoup in `PatientPainManagementRequestTest`.
- [ ] 3.3 Run `./mvnw spotless:apply && ./mvnw verify` and verify clean build, JTE precompile, NullAway, Spotless, ArchUnit, Testcontainers PostgreSQL tests, and Javadoc doclint.

## Workflow follow-up

- Archive the change after implementation passes review and verification.
