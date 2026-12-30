# Tasks

## 1. Schema Approval Gate & Migration

- [x] 1.1 **Schema Approval Gate:** User approved simplified `V5__create_pain_management_manual_visits.sql` DDL (no `visit_timing` column or timing `CHECK` constraint; upcoming vs. past derived from `visit_date` and optional `visit_time`).
- [ ] 1.2 Create `src/main/resources/db/migration/V5__create_pain_management_manual_visits.sql` matching the approved DDL (no timing `CHECK` constraint; never editing `V1`–`V4`), add `PainManagementManualVisitEntity` and `PainManagementManualVisitRepository` with full Javadoc provenance/preconditions, and verify columns, row auditing, and index via a Testcontainers PostgreSQL repository test.

## 2. Auditing, Domain Service & Validation

- [ ] 2.1 Add `PAIN_MANAGEMENT_VISIT_LOGGED`, `PAIN_MANAGEMENT_VISIT_UPDATED`, and `PAIN_MANAGEMENT_VISIT_DELETED` to `AuditEventType` and allowlist `visitId`, derived `visitTiming`, and `visitSource` in `AuditService`; verify non-allowlisted keys (`clinicName`, `specialistName`, `notes`) are stripped in `AuditServiceTest`.
- [ ] 2.2 Add `spine.outpatient.pain.suggested-clinics` to `PainManagementProperties` and `application.properties` (3 default Philadelphia clinics), implement `PainVisitTiming` (derived transient enum), `PainVisitSource`, `PainClinicSuggestion`, `PainManagementManualVisitInput` (`[today - 730d, today + 365d]` single range), `PainManagementVisitNotFoundException`, `PainManagementVisitValidationException`, and extend `PainVisitService` for date-derived upcoming/past classification (same-day `visit_time == null` or `>= now` is upcoming), timeless-first upcoming merge, newest-first past visits, deduplicated clinic suggestions (`Epic` > `Recent` > `Suggested`), uniform `VISIT_SCHEDULED` referral hiding, fail-closed FHIR outage behavior, and CRUD with `REQUIRES_NEW` audits; verify via `PainVisitServiceTest`.

## 3. Controllers, External JS & Templates

- [ ] 3.1 Extend `PatientPainVisitsController` with `POST /patient/pain-management/visits`, `GET .../visits/{visitId}/edit`, `PATCH .../visits/{visitId}`, and `DELETE .../visits/{visitId}` (HTMX `200` + `toastOob`, non-HTMX `POST` `303 See Other` to `/patient/pain-management`, `422` validation form via `HX-Retarget`/`HX-Reswap`, ownership-before-validation `404` for missing/cross-patient IDs), and update `PatientPainManagementSummaryController` to pass `patientUuid` for manual-visit summary integration; verify route security, CSRF, `422`, `404`, `303`, fail-closed outages, and `patientId` ignoring in `PatientPainManagementRequestTest`.
- [ ] 3.2 Add external CSP-safe `src/main/resources/static/js/pain-management.js` (collapsible `+ Outside Visit` form toggle, client-side clinic autocomplete with hidden suggestion store & non-destructive specialist auto-fill, two-step inline delete confirmation — no timing toggle), wire it in `shell.jte` via `extraScript = "/js/pain-management.js"`, add create/edit form partial(s) (`visitForm.jte`, concise `Save` / neutral `Cancel`, `hx-disabled-elt`, `buttonSpinner`, `visitDate` defaulting to `today`), update `visits.jte` (`+ Outside Visit` in all states, `Epic Synced` vs `Outside Log` badges, no `"Shared with Dr. Thorne"` or Jefferson fallback, dedicated unpaginated newest-first `Past Outside Visits` list), update `summary.jte` (compact `Outside Log` badge + dynamic footer note `"Synced from Epic · outside visits logged"`), and update `messages.properties`; verify rendering, badges, and CSP compliance (zero inline scripts/`on*` handlers) via Jsoup in `PatientPainManagementRequestTest`.

## 4. Full Verification

- [ ] 4.1 Run `./mvnw spotless:apply && ./mvnw verify` and verify frontend build, JTE precompilation, Error Prone + NullAway, Spotless check, ArchUnit, Testcontainers PostgreSQL tests, and zero-error Javadoc doclint.

## Workflow follow-up

- Archive the change after implementation passes review and verification.
