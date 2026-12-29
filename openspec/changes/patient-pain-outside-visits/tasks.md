# Tasks

## 1. Schema Approval Gate & Migration

- [ ] 1.1 **Schema Approval Gate:** Present proposed `V5__create_pain_management_manual_visits.sql` DDL and column/constraint/index justifications to the user and record explicit approval before creating any migration file.
- [ ] 1.2 Create `src/main/resources/db/migration/V5__create_pain_management_manual_visits.sql` (never editing `V1`–`V4`), add `PainManagementManualVisitEntity` and `PainManagementManualVisitRepository` with full Javadoc provenance/preconditions, and verify constraints, row auditing, and index via a Testcontainers PostgreSQL repository test.

## 2. Auditing, Domain Service & Validation

- [ ] 2.1 Add `PAIN_MANAGEMENT_VISIT_LOGGED`, `PAIN_MANAGEMENT_VISIT_UPDATED`, and `PAIN_MANAGEMENT_VISIT_DELETED` to `AuditEventType` and allowlist `visitId`, `visitTiming`, and `visitSource` in `AuditService`; verify non-allowlisted keys (`clinicName`, `specialistName`, `notes`) are stripped in `AuditServiceTest`.
- [ ] 2.2 Implement `PainVisitTiming`, `PainVisitSource`, `PainManagementManualVisitInput`, `PainManagementVisitNotFoundException`, `PainManagementVisitValidationException`, and extend `PainVisitService` to merge upcoming manual visits with Epic visits, compute deduplicated clinic suggestions, and persist CRUD with `REQUIRES_NEW` audits; verify via `PainVisitServiceTest`.

## 3. Controllers, External JS & Templates

- [ ] 3.1 Extend `PatientPainVisitsController` with `POST /patient/pain-management/visits`, `GET .../visits/{visitId}/edit`, `PATCH .../visits/{visitId}`, and `DELETE .../visits/{visitId}` (returning `200` + `toastOob`, `422` validation form, or `404` missing/cross-patient); verify route security, CSRF, `422`, `404`, and `patientId` ignoring in `PatientPainManagementRequestTest`.
- [ ] 3.2 Add external CSP-safe `src/main/resources/static/js/pain-management.js` (timing toggle, client-side clinic autocomplete, specialist auto-fill, two-step inline delete confirmation), wire it in `shell.jte`, add `visitForm.jte`, and update `visits.jte` and `messages.properties` (with `hx-disabled-elt`, `buttonSpinner`, `Cancel` buttons, and zero inline scripts/`on*` handlers); verify rendering and CSP compliance via Jsoup in `PatientPainManagementRequestTest`.

## 4. Full Verification

- [ ] 4.1 Run `./mvnw spotless:apply && ./mvnw verify` and verify frontend build, JTE precompilation, Error Prone + NullAway, Spotless check, ArchUnit, Testcontainers PostgreSQL tests, and zero-error Javadoc doclint.

## Workflow follow-up

- Archive the change after implementation passes review and verification.
