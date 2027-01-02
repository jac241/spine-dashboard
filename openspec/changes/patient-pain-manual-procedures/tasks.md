# Tasks

## 1. Approved V6 Migration, Entity & Locked Repository

- [x] 1.1 Create approved `src/main/resources/db/migration/V6__create_pain_management_manual_procedures.sql` (never editing `V1`–`V5`) with `chk_pain_management_manual_procedure_duration` and `idx_pain_management_manual_procedures_patient_date`; extend `SchemaMigrationTest` to verify the table, columns, constraint, and index.
- [x] 1.2 Add `PainManagementManualProcedureEntity` and `PainManagementManualProcedureRepository` (including ownership-scoped `@Lock(LockModeType.PESSIMISTIC_WRITE)` `findLockedByIdAndPatientId`) with Javadoc provenance/preconditions, and verify persistence, row auditing, and valid/invalid duration `CHECK` constraint cases via a Testcontainers PostgreSQL repository test (`PainManagementPersistenceTest`).

## 2. Enums, Epic Procedure Keywords, Auditing & Pure Aggregator

- [x] 2.1 Add `PainProcedureType` (9 options including `SACROILIAC_JOINT_INJECTION`, `MILD_PROCEDURE`, `INTRACEPT_PROCEDURE`, and `UNSURE`), `SpinalLaterality`, `PainReliefLevel`, `PainReliefDurationUnit` (`DAYS`, `WEEKS`, `MONTHS`), `PainProcedureSource`, and `PainManagementManualProcedureInput`; add `"Sacroiliac Joint Injection"`, `"Minimally Invasive Lumbar Decompression"`, `"MILD Procedure"`, `"Intracept"`, and `"Basivertebral Nerve Ablation"` to `PainManagementProperties.Procedures.keywords` (avoiding bare `"MILD"`) and verify in `PainManagementPropertiesTest` and `PainProcedureClassifierTest`.
- [x] 2.2 Add `PAIN_MANAGEMENT_PROCEDURE_LOGGED`, `PAIN_MANAGEMENT_PROCEDURE_UPDATED`, and `PAIN_MANAGEMENT_PROCEDURE_DELETED` to `AuditEventType` and extend `AuditService` allowlist strictly with `procedureId`, `procedureSource`, and `reliefLevel` (dropping `procedureType`, `spinalLevel`, `laterality`, `clinicName`, `performerName`, and duration); verify in `AuditServiceTest`.
- [x] 2.3 Extract package-private `PainProcedureAggregator` for newest-first calendar-date merging (null Epic dates last; deterministic tie-breakers: `EPIC` before `MANUAL`, timestamp desc, ID asc) and decoupled clinic suggestions (`Epic Procedure` > `Recent` local manual procedures + manual pain visits > `Suggested` using `FhirAppointments.normalizeClinicKey`), with fast unit tests in `PainProcedureAggregatorTest`.

## 3. Hardened `PainProcedureService` & Spring-Context Integration Tests

- [x] 3.1 Extend `PainProcedureService` (single Spring DI constructor, non-null `TransactionTemplate`, `@Observed` spans invoking `loadProcedures` on `this`, `FhirAppointments.stripToNull`, fail-closed on FHIR outage) with `loadProcedures(UUID, String, FhirCallContext)` returning `PainProceduresOverview`, `loadManualProcedureForEdit`, `createManualProcedure`, `updateManualProcedure`, and `deleteManualProcedure` using short DB-only `TransactionTemplate` blocks, `PESSIMISTIC_WRITE` locks, and atomic `AuditService.recordInCurrentTransaction` with shared `AuditActor`.
- [x] 3.2 Update Spring-context `PainProcedureServiceTest` (`AbstractWebIntegrationTest` + Testcontainers PostgreSQL + WireMock + `MutableTestClock`), `DemoModeDisabledTest`, and `HapiFhirContainerIT` covering merged ordering, cross-field duration validation, ownership isolation, row locking, atomic non-PHI audits, and fail-closed FHIR outages.

## 4. Controller, Form, Presenter, Templates, JS & `"Entered by you"` Badges

- [x] 4.1 Add `PainManagementManualProcedureForm`, `PainManagementProcedureNotFoundException`, `PainManagementProcedureValidationException`, and extend `PatientPainProceduresController` with `POST`, `GET /{procedureId}/edit`, `PATCH /{procedureId}`, and `DELETE /{procedureId}` (`200` + `toastOob`, post-commit FHIR outage `toastOob`, non-HTMX `303 See Other`, `422` with `HX-Retarget`/`HX-Reswap: outerHTML`, ownership-before-validation `404`); update `PainManagementPresenter` and `PainManagementPresenterTest`.
- [x] 4.2 Add `procedureForm.jte` and `procedureCard.jte`, update `procedures.jte` (collapsed-by-default create form in populated and empty states, native `<input type="radio">` relief pills, exact duration controls, concise `Save` / neutral `Cancel`, `hx-disabled-elt` + `buttonSpinner`, decoupled `#pain-procedure-clinic-suggestions-store`, shared two-step inline delete markers), and extend `/js/pain-management.js` with `NO_RELIEF` duration disabling, comma-tokenized multi-level spinal autocomplete + quick-pick chips, and store-parameterized clinic autocomplete with non-destructive `performerName` paired autofill.
- [x] 4.3 Standardize manual-entry badges to `"Entered by you"` in `messages.properties` across Pain Procedures, Pain Visits (`patient.pain.source.outside`), `#pain-management-summary`, and Physical Therapy (`patient.pt.source.manual`, `patient.pt.form.location_source.manual_entry`); verify CRUD, cross-field `422`, ownership `404`, CSP, and badge assertions in `PatientPainManagementRequestTest` and existing PT request/presenter tests.

## 5. Living Assumptions Register & Full Verification

- [x] 5.1 Create concise `docs/clinical-and-product-assumptions.md` capturing clinical/product assumptions and open questions for Jefferson surgeons and implementation teams, and add a brief pointer in `AGENTS.md`.
- [x] 5.2 Run `./mvnw spotless:apply && ./mvnw verify` and verify clean build, JTE precompile, Error Prone + NullAway, Spotless, ArchUnit, Testcontainers PostgreSQL tests, and Javadoc doclint.

## Workflow follow-up

- Archive the change after implementation passes review and verification.
