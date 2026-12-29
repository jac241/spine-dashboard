# Proposal

## Why

Patients viewing `/patient/physical-therapy/sessions` currently see a read-only schedule with disabled preview controls and cannot log outside/manual PT sessions or record symptom relief on Epic-synced visits. Adding local PostgreSQL persistence for manual sessions and per-session relief ratings enables authentic therapy tracking and real latest-rated relief metrics across `/patient/physical-therapy/sessions` and `/patient` while keeping Epic FHIR R4 strictly read-only.

## What Changes

- **Flyway schema migrations (`V3__create_physical_therapy_logging.sql` + `V4__rename_physical_therapy_tables.sql`)**: Add two locally owned PostgreSQL tables without modifying `V1`, `V2`, or `audit_events` DDL (`V3` creates the original `pt_*` tables preserving checksum `-856232534`, and `V4` renames them, their constraints, and indexes to `physical_therapy_*`):
  - `physical_therapy_manual_sessions`: local system of record for patient-entered outside/manual PT sessions (`id`, `patient_id`, `visit_date`, `modality`, `clinic_name`, `therapist_name`, `relief_outcome`, `relief_percent`, row-audit columns, relief check constraint, and `(patient_id, visit_date DESC, created_at DESC)` index).
  - `physical_therapy_epic_session_ratings`: local relief ratings keyed uniquely by `(patient_id, fhir_appointment_id)` with zero duplicated Epic clinic/therapist/date PHI, relief check constraint, and `(patient_id)` index.
  - No `pt_locations` table (autocomplete derives from live Epic PT appointments and recent `physical_therapy_manual_sessions`); `pt_relief_checkins` (the `/patient` quick check-in widget) is deferred.
- **Audit trail additions**: Extend `AuditEventType` with `PHYSICAL_THERAPY_SESSION_LOGGED`, `PHYSICAL_THERAPY_SESSION_UPDATED`, `PHYSICAL_THERAPY_SESSION_DELETED`, and `PHYSICAL_THERAPY_RELIEF_RATED`, and extend `AuditService.ALLOWED_DETAIL_KEYS` with non-PHI allowlisted keys (`sessionId`, `fhirAppointmentId`, `reliefOutcome`, `sessionSource`).
- **Domain, persistence, and identity resolver updates**:
  - Extend `PatientFhirCallContextResolver.ResolvedPatientContext` to validate and expose `UUID patientUuid` strictly from server-side `SpineUserPrincipal`.
  - Add JPA entities/repositories (`PhysicalTherapyManualSessionEntity`, `PhysicalTherapyEpicSessionRatingEntity`, `PhysicalTherapyManualSessionRepository`, `PhysicalTherapyEpicSessionRatingRepository`), closed 8-value `PhysicalTherapyModality` enum (the 7 stitch modalities plus `UNSURE`, stored as `VARCHAR(64)` with no rigid DB `CHECK` constraint), `PhysicalTherapyReliefOutcome` (`IMPROVED`, `NO_CHANGE`, `WORSE`), `PhysicalTherapyReliefRating`, `PhysicalTherapySessionSource` (`EPIC`, `MANUAL`), `PhysicalTherapyLocationSuggestion`, and a 5th status `PhysicalTherapyStatus.COMPLETED_ONLY`.
  - Update `PhysicalTherapyService` to merge Epic `fulfilled` visits (with overlaid `physical_therapy_epic_session_ratings`) and `physical_therapy_manual_sessions` within the shared `spine.outpatient.pt.lookback-days` (`180`-day) window, compute the latest rated session's relief for summary cards, derive deduplicated `Previous PT Locations` autocomplete suggestions (Epic winning on normalized clinic-name match), support manual session CRUD (hard-delete + audit), enforce FHIR ownership verification on Epic rating upserts, and keep Epic FHIR failures failing the whole fragment with the calm retry banner.
- **Rails-style REST endpoints and controllers**:
  - Update `PatientPhysicalTherapySummaryController` (`GET /patient/physical-therapy/summary`, `summary#show`) to return combined Epic + manual counts and latest rated relief.
  - Update `PatientPhysicalTherapySessionsController` (`GET /patient/physical-therapy/sessions`, `sessions#index`) and add manual session CRUD actions: `POST /patient/physical-therapy/sessions` (`#create`), `GET /patient/physical-therapy/sessions/{sessionId}/edit` (`#edit`), `PATCH /patient/physical-therapy/sessions/{sessionId}` (`#update`), and `DELETE /patient/physical-therapy/sessions/{sessionId}` (`#destroy`).
  - Add `PatientPhysicalTherapySessionRatingsController` for singular nested relief rating resources: `PUT /patient/physical-therapy/sessions/{sessionId}/rating` (`sessions/rating#update`) and `PUT /patient/physical-therapy/epic-sessions/{fhirAppointmentId}/rating` (`epic_sessions/rating#update`).
- **Interactive UI templates and CSP-safe external JS**:
  - Activate the inline `Log PT Session` form (`Visit Date` defaulted to today in clinic timezone; modality, clinic, therapist, and relief blank/unselected; `+ Log Visit` scrolls/focuses it), inline edit/delete controls (two-step inline confirmation), and per-session Symptom Relief controls (explicit `Save Relief` button on dirty cards; `IMPROVED` uses `5–100%` step 5, `NO_CHANGE`/`WORSE` lock to `0%` with disabled slider).
  - Embed deduplicated `Previous PT Locations` suggestions in the hydrated `/sessions` response and add external `/js/pt-logging.js` (zero inline `<script>` or `on*` handlers) for client-side filtering, therapist auto-fill, outcome/slider coupling, dirty-state `Save Relief`, two-step delete confirmation, and `+ Log Visit` focus/scroll.
- **Unseeded Demo Mode persistence**: Leave `physical_therapy_manual_sessions` and `physical_therapy_epic_session_ratings` unseeded on startup so demo personas start with zero fabricated ratings/manual logs and live mutations persist in PostgreSQL.

## Explicit Non-Goals

- `/patient` quick PT check-in widget (`pt_relief_checkins` table and `POST /patient/physical-therapy/check-ins` endpoint) — deferred.
- Dedicated `pt_locations` table or server-side `GET /patient/physical-therapy/locations` endpoint.
- Modality tagging or overrides on Epic-synced appointments (`physical_therapy_epic_session_ratings` stays strictly relief-only).
- Epic FHIR write-backs (`DocumentReference`, `QuestionnaireResponse`, or `Observation` creation).
- Pre-seeding demo relief ratings or manual PT visits on startup.
- Degraded manual-only rendering when Epic FHIR is unavailable (`FhirDataUnavailableException` fails the full PT fragment with the inline retry banner).

## Capabilities

### New Capabilities

None — this change extends two existing capabilities rather than introducing a new top-level capability.

### Modified Capabilities

- `identity-and-audit-schema`: Adds `V3__create_physical_therapy_logging.sql` + `V4__rename_physical_therapy_tables.sql` (resulting in `physical_therapy_manual_sessions` and `physical_therapy_epic_session_ratings` with exact column types, constraints, and indexes) plus PT workflow audit event types and non-PHI allowlisted `audit_events.details` keys.
- `patient-physical-therapy`: Replaces disabled preview controls with persisted manual PT session CRUD, per-session Symptom Relief ratings on both Epic and manual cards with FHIR ownership verification, merged 180-day reverse-chronological completed-session pagination, `PhysicalTherapyStatus.COMPLETED_ONLY`, latest-rated summary relief, embedded client-side location autocomplete, and unseeded Demo Mode persistence.

## Impact

- **Database & Audit:** New `src/main/resources/db/migration/V3__create_physical_therapy_logging.sql` and `src/main/resources/db/migration/V4__rename_physical_therapy_tables.sql`; updates to `AuditEventType`, `AuditService`, `SchemaMigrationTest`, and `AuditServiceTest`.
- **PT Domain & Persistence (`edu.jefferson.spine.physicaltherapy`):** New `PhysicalTherapyModality`, `PhysicalTherapyReliefOutcome`, `PhysicalTherapyReliefRating`, `PhysicalTherapySessionSource`, `PhysicalTherapyLocationSuggestion`, `PhysicalTherapyManualSessionEntity`, `PhysicalTherapyEpicSessionRatingEntity`, `PhysicalTherapyManualSessionRepository`, `PhysicalTherapyEpicSessionRatingRepository`, and input/command records; updates to `PhysicalTherapyStatus`, `PhysicalTherapySession`, `PhysicalTherapySummary`, `PhysicalTherapySessions`, and `PhysicalTherapyService`.
- **Web, Presenter & Templates (`edu.jefferson.spine.web`, `src/main/jte`, `src/main/resources/static/js`):** Updates to `PatientFhirCallContextResolver`, `PhysicalTherapyPresenter`, PT view records, `PatientPhysicalTherapySummaryController`, `PatientPhysicalTherapySessionsController`, `messages.properties`, `layout/patient.jte`, and `src/main/jte/patient/physicalTherapy/*`; new `PatientPhysicalTherapySessionRatingsController`, form DTOs, edit/form/OOB JTE partials, and `src/main/resources/static/js/pt-logging.js`.
- **Tests:** Unit, JPA repository, WireMock, `MockMvcTester`/Jsoup, and `SchemaMigrationTest` coverage verifying V3 constraints, audit events, FHIR ownership checks, `422`/`404` handling, merged pagination, `COMPLETED_ONLY`, autocomplete ordering, and zero inline JS/CSP compliance.
- **Preserved untouched:** `tailwind.config.js`, `DESIGN.md`, `FEASIBILITY_AND_ARCHITECTURE.md`, `screens/**`, `V1__create_identity_and_audit.sql`, `V2__create_spring_session.sql`, `application-epic.properties`, `EpicOAuth2Config.PHASE_1_READ_ONLY_SCOPES`, `src/main/resources/static/js/app.js`, and existing unrelated working tree files (`AGENTS.md`, `html/`).
