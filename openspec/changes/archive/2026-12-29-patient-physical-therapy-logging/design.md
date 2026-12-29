# Design

## Context

See [proposal.md](proposal.md) for motivation and scope. Current codebase state constraining the design:

- `PhysicalTherapyService` orchestrates read-only FHIR R4 reads via `FhirAppointmentLoader` and `FhirCallScope` across `Appointment`, `Practitioner`, `PractitionerRole`, `Location`, and conditional `ServiceRequest`, using `spine.outpatient.pt.lookback-days` (default `180`) and `spine.outpatient.pt.completed-page-size` (default `5`).
- `PatientPhysicalTherapySummaryController` (`GET /patient/physical-therapy/summary`) and `PatientPhysicalTherapySessionsController` (`GET /patient/physical-therapy/sessions`) delegate identity and token validation to `PatientFhirCallContextResolver`, which currently exposes `fhirPatientId` and `FhirCallContext` (not yet `patientUuid`).
- `PhysicalTherapyPresenter` formats pure domain records (`PhysicalTherapySummary`, `PhysicalTherapySessions`, `PhysicalTherapyCompletedPage`, `PhysicalTherapySession`) into immutable JTE view models via `ClinicalDisplayFormatter`. `ArchitectureRulesTest` enforces that `edu.jefferson.spine.physicaltherapy` never depends on `..web..`, `MyChartProperties`, `URLEncoder`, or `DateTimeFormatter`, that every package has `@NullMarked`, that only `org.jspecify.annotations.Nullable` is used, that controllers never inject `IGenericClient`, and that `/patient/**` controllers never accept client-supplied `patientId`.
- `AuditService.record(...)` writes to `audit_events` in `REQUIRES_NEW` and filters `details` through `ALLOWED_DETAIL_KEYS`.
- `application.properties` already enables `spring.mvc.hiddenmethod.filter.enabled=true` (`_method=PATCH/PUT/DELETE`), and `src/main/resources/static/js/app.js` already injects CSRF headers on HTMX requests and swaps HTTP `403`/`422` responses.
- `ValidationHelper` wraps Spring `BindingResult` for inline field errors inside JTE templates.
- `SchemaMigrationTest` asserts the exact list of tables in `public` (`audit_events`, `flyway_schema_history`, `patients`, `spring_session`, `spring_session_attributes`).
- Strict CSP (`default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'`) forbids inline `<script>` blocks and inline `on*` event attributes.

## Goals / Non-Goals

**Goals:**
- Keep local PostgreSQL schema minimal, normalized, and strictly provenance-separated (`physical_therapy_manual_sessions` vs. `physical_therapy_epic_session_ratings`) with zero drift between `V3__create_physical_therapy_logging.sql` + `V4__rename_physical_therapy_tables.sql` and specs.
- Reuse existing Rails-style singular/collection patterns, `PatientFhirCallContextResolver`, `AuditService`, `ValidationHelper`, `PhysicalTherapyPresenter`, and `app.js` CSRF/`422` handling.
- Keep `edu.jefferson.spine.physicaltherapy` pure of web/formatting dependencies (enforced by `ArchitectureRulesTest`).
- Ensure every rating write against an Epic appointment verifies ownership against live FHIR `fulfilled` PT appointments.
- Keep client-side interactivity (location autocomplete, outcome/slider coupling, dirty `Save Relief`, two-step delete confirm, `+ Log Visit` focus) resilient to HTMX swaps via document-level event delegation in external `/js/pt-logging.js`.

**Non-Goals:**
- Implementing `pt_relief_checkins` / quick check-in widget, `pt_locations` table, or server-side autocomplete endpoint.
- Modality tagging/overrides on Epic visits.
- Degraded manual-only rendering when Epic FHIR fails.
- Seeding sample rows in `physical_therapy_manual_sessions` or `physical_therapy_epic_session_ratings` during Demo Mode startup.

## Decisions

### 1. Verbatim `V3__create_physical_therapy_logging.sql` + `V4__rename_physical_therapy_tables.sql` Schema & Rationale

`V3` preserves its original checksum (`-856232534`) creating `pt_manual_sessions` and `pt_epic_session_ratings`; `V4` renames the tables, constraints, and indexes to the final `physical_therapy_*` names shown below:

```sql
CREATE TABLE physical_therapy_manual_sessions (
    id              UUID PRIMARY KEY,
    patient_id      UUID         NOT NULL REFERENCES patients (id),
    visit_date      DATE         NOT NULL,
    modality        VARCHAR(64)  NOT NULL,
    clinic_name     VARCHAR(255) NOT NULL,
    therapist_name  VARCHAR(255),
    relief_outcome  VARCHAR(16)  NOT NULL,
    relief_percent  SMALLINT     NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    created_by      VARCHAR(255) NOT NULL,
    updated_by      VARCHAR(255) NOT NULL,
    CONSTRAINT chk_physical_therapy_manual_relief
        CHECK (
            (relief_outcome = 'IMPROVED' AND relief_percent BETWEEN 5 AND 100 AND relief_percent % 5 = 0)
            OR (relief_outcome IN ('NO_CHANGE', 'WORSE') AND relief_percent = 0)
        )
);

CREATE INDEX idx_physical_therapy_manual_sessions_patient_date
    ON physical_therapy_manual_sessions (patient_id, visit_date DESC, created_at DESC);

CREATE TABLE physical_therapy_epic_session_ratings (
    id                   UUID PRIMARY KEY,
    patient_id           UUID         NOT NULL REFERENCES patients (id),
    fhir_appointment_id  VARCHAR(128) NOT NULL,
    relief_outcome       VARCHAR(16)  NOT NULL,
    relief_percent       SMALLINT     NOT NULL,
    created_at           TIMESTAMPTZ  NOT NULL,
    updated_at           TIMESTAMPTZ  NOT NULL,
    created_by           VARCHAR(255) NOT NULL,
    updated_by           VARCHAR(255) NOT NULL,
    CONSTRAINT uq_physical_therapy_epic_session_ratings_patient_appt
        UNIQUE (patient_id, fhir_appointment_id),
    CONSTRAINT chk_physical_therapy_epic_relief
        CHECK (
            (relief_outcome = 'IMPROVED' AND relief_percent BETWEEN 5 AND 100 AND relief_percent % 5 = 0)
            OR (relief_outcome IN ('NO_CHANGE', 'WORSE') AND relief_percent = 0)
        )
);

CREATE INDEX idx_physical_therapy_epic_session_ratings_patient
    ON physical_therapy_epic_session_ratings (patient_id);
```

- **Why two focused tables over one polymorphic `pt_sessions` table:** Keeps strict `NOT NULL` constraints on `visit_date`, `modality`, and `clinic_name` for manual rows without nullable-column soup or partial unique indexes; enforces clean data provenance by never copying Epic clinic/therapist/date PHI locally; matches distinct lifecycles (manual full CRUD vs. Epic 1-to-1 rating upsert).
- **Why no `CHECK` constraint on `modality`:** Closed 8-value `PhysicalTherapyModality` enum enforces valid values in Java (`422` on invalid input), allowing future additions without a Flyway migration.
- **Why no `pt_locations` table:** Autocomplete merges live Epic PT appointments and recent `physical_therapy_manual_sessions` within the 180-day window, avoiding stale duplicate clinic rows.
- **Why hard delete on `physical_therapy_manual_sessions`:** Avoids `deleted_at IS NULL` predicate leaks across queries/counts while preserving append-only history via `audit_events` (`PHYSICAL_THERAPY_SESSION_DELETED`).

### 2. Audit Trail Extensions (Zero DDL Change to `audit_events`)

- Add enum constants to `AuditEventType`: `PHYSICAL_THERAPY_SESSION_LOGGED`, `PHYSICAL_THERAPY_SESSION_UPDATED`, `PHYSICAL_THERAPY_SESSION_DELETED`, `PHYSICAL_THERAPY_RELIEF_RATED`.
- Extend `AuditService.ALLOWED_DETAIL_KEYS` with: `"sessionId"`, `"fhirAppointmentId"`, `"reliefOutcome"`, `"sessionSource"`.
- Record events using `AuditService.record(...)` (`REQUIRES_NEW`), passing `principal.actorIssuer()`, `principal.actorSubject()`, `principal.actorFhirUser()`, `principal.role()`, `patientUuid`, `request.getRemoteAddr()`, and allowlisted details only. Never pass `clinicName`, `therapistName`, or raw clinical text.

### 3. Domain Model, Enums, and Persistence Entities

- **`PhysicalTherapyModality` (8 closed values):** `MCKENZIE_EXTENSION_CORE` (`"McKenzie Extension & Core"`), `LUMBAR_STABILIZATION` (`"Lumbar Stabilization"`), `MANUAL_THERAPY_TRACTION` (`"Manual Therapy & Traction"`), `NERVE_GLIDING_SCIATIC` (`"Nerve Gliding / Sciatic Mobility"`), `AQUATIC_THERAPY` (`"Aquatic Therapy"`), `DRY_NEEDLING_SOFT_TISSUE` (`"Dry Needling / Soft Tissue"`), `OTHER_HOME_PROGRAM` (`"Other / Home Program"`), `UNSURE` (`"Unsure"`).
- **`PhysicalTherapyReliefOutcome`:** `IMPROVED`, `NO_CHANGE`, `WORSE`.
- **`PhysicalTherapyReliefRating` record:** `(PhysicalTherapyReliefOutcome outcome, int percent)` with compact constructor/factory enforcing `(IMPROVED && percent in 5..100 && percent % 5 == 0)` or `(NO_CHANGE/WORSE && percent == 0)`.
- **`PhysicalTherapySessionSource`:** `EPIC`, `MANUAL`.
- **`PhysicalTherapyStatus`:** Add `COMPLETED_ONLY` (zero upcoming, zero active referral, `>= 1` Epic or manual completed session in window). `NO_RECORDS` applies strictly when upcoming = 0, completed = 0, and active referral = null.
- **`PhysicalTherapyLocationSuggestion` record:** `(String clinicName, @Nullable String streetAddress, @Nullable String lastTherapistName, LocalDate lastVisitDate, PhysicalTherapySessionSource source)`.
- **Entities:** `PhysicalTherapyManualSessionEntity` (`@Table(name = "physical_therapy_manual_sessions")`, `@EntityListeners(AuditingEntityListener.class)`) and `PhysicalTherapyEpicSessionRatingEntity` (`@Table(name = "physical_therapy_epic_session_ratings")`, `@EntityListeners(AuditingEntityListener.class)`). Both generate `UUID.randomUUID()` on construction (matching `PatientEntity`).
- **Repositories:**
  - `PhysicalTherapyManualSessionRepository`: `findByPatientIdAndVisitDateGreaterThanEqualOrderByVisitDateDescCreatedAtDesc(UUID patientId, LocalDate fromDate)`, `findByIdAndPatientId(UUID id, UUID patientId)`.
  - `PhysicalTherapyEpicSessionRatingRepository`: `findByPatientId(UUID patientId)`, `findByPatientIdAndFhirAppointmentId(UUID patientId, String fhirAppointmentId)`.
- **Domain records updated:** `PhysicalTherapySession` carries `PhysicalTherapySessionSource source`, `@Nullable UUID manualSessionId` (null for Epic), `@Nullable String fhirAppointmentId` (null for Manual), `LocalDate visitDate` (clinic-local date for sorting/edit defaults), `@Nullable PhysicalTherapyModality modality`, and `@Nullable PhysicalTherapyReliefRating reliefRating`. `PhysicalTherapySummary` and `PhysicalTherapySessions` add `@Nullable PhysicalTherapyReliefRating latestReliefRating`; `PhysicalTherapySessions` adds `List<PhysicalTherapyLocationSuggestion> locationSuggestions` and `LocalDate minVisitDate` / `LocalDate maxVisitDate`.

### 4. `PatientFhirCallContextResolver` Extension

- Update `ResolvedPatientContext` to `(UUID patientUuid, String fhirPatientId, FhirCallContext callContext)`.
- Validate `principal.patientUuid() != null` alongside `fhirPatientId` (throwing `FhirUnauthorizedException` if missing) so every `/patient/physical-therapy/**` controller and service call inherits strict server-side identity isolation without repeating null checks.
- Note: Existing callers (`PatientSpineVisitsController`) keep working with zero behavior change.

### 5. `PhysicalTherapyService` Orchestration (Read, Merge, Write, Ownership)

- **Lookback window:** `LocalDate today = LocalDate.ofInstant(clock.instant(), clinicZone); LocalDate fromDate = today.minusDays(ptProperties.lookbackDays());` — shared identically by Epic `Appointment.Search`, `PhysicalTherapyManualSessionRepository` query, and manual session create/edit validation (`fromDate <= visitDate <= today`).
- **Merged completed sorting:** Sort descending by:
  1. `visitDate` (clinic-local `LocalDate`: `LocalDate.ofInstant(appt.start, clinicZone)` for Epic, `entity.getVisitDate()` for Manual).
  2. `sortInstant` (`appt.start` for Epic, `entity.getCreatedAt()` fallback `visitDate.atStartOfDay(clinicZone).toInstant()` for Manual).
  3. Deterministic ID string (`fhirAppointmentId` or `manualSessionId.toString()`).
  Number reverse-chronologically across the merged total (`Visit #N` down to `Visit #1`), then slice `[(page-1)*pageSize, min(page*pageSize, total))`.
- **Stage 3 `Location` fetching:** Fetch `Location` for upcoming Epic PT visits, Epic PT visits inside the current merged page slice, and any additional distinct Epic PT `Location` references needed to populate street addresses for autocomplete (typically 1–3 locations total). `loadCompletedPage` remains strictly slice-scoped (no `ServiceRequest`, no autocomplete enrichment).
- **Latest-rated relief metric:** Iterate the merged completed list in descending order and take the first non-null `PhysicalTherapyReliefRating`. Null when zero sessions in the window are rated.
- **Autocomplete derivation (`Previous PT Locations`):**
  - Collect `(clinicName, streetAddress, clinicianName, visitDate, source)` from upcoming + completed Epic PT visits (preferring most recent visit per clinic for `lastTherapistName` and `lastVisitDate`) and from `physical_therapy_manual_sessions` in the 180-day window.
  - Normalize key via `clinicName.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ")`.
  - When the same normalized key appears in both sources, keep the `EPIC` entry (preserving `streetAddress` and `EPIC` badge), taking the max `lastVisitDate` and the therapist from the most recent visit with a non-blank therapist name.
  - Sort descending by `lastVisitDate`, tie-breaking `EPIC` before `MANUAL`, then `clinicName` ascending.
- **Epic FHIR failure handling:** Any `FhirDataUnavailableException` propagates out of `loadSummary`, `loadSessions`, `loadCompletedPage`, and Epic rating `PUT` to render the calm retry banner (no degraded manual-only view).
- **Epic rating `PUT` ownership verification:**
  - Validate `fhirAppointmentId` against `^[A-Za-z0-9\-\.]{1,64}$` (reject invalid format with `404`).
  - Run the patient's FHIR PT appointment read (Stage 1 + Stage 2) and confirm `{fhirAppointmentId}` matches a `fulfilled` PT appointment in the patient's lookback window. Return `404` (`PhysicalTherapySessionNotFoundException`) if absent or non-PT or non-`fulfilled`.
  - Fetch `Location` for that single matched appointment so the re-rendered card has complete clinic/therapist metadata.
  - Upsert `physical_therapy_epic_session_ratings` keyed on `(patientUuid, fhirAppointmentId)`, record `PHYSICAL_THERAPY_RELIEF_RATED`, recompute `latestReliefRating` (and `visitNumber` in the merged 180-day window), and return `(updatedCard, updatedOverviewStats)`.
- **Manual CRUD & ownership:**
  - Validate `visitDate` (`fromDate <= visitDate <= today`), `modality` (`PhysicalTherapyModality`), `clinicName` (trimmed, non-blank, `<= 255`), `therapistName` (trimmed, blank->`null`, `<= 255`), `reliefOutcome` + `reliefPercent` (`PhysicalTherapyReliefRating`).
  - On `edit`/`update`/`destroy`/`rateManual`, look up via `findByIdAndPatientId(sessionId, patientUuid)`; throw `PhysicalTherapySessionNotFoundException` (`404`) if absent.
  - Hard-delete via `manualSessionRepository.delete(entity)` and commit `PHYSICAL_THERAPY_SESSION_DELETED` in `audit_events` (`REQUIRES_NEW`).
  - On manual `create`/`update`/`destroy`, return the refreshed full `PhysicalTherapySessions` aggregate so `#pt-sessions` updates atomically (`Visit #N`, counts, `PhysicalTherapyStatus`, `latestReliefRating`, autocomplete suggestions).

### 6. Rails-Style Endpoint Table & HTMX Swap Contracts

| Controller | Method & Path | Action | Success Response | Error Response |
|---|---|---|---|---|
| `PatientPhysicalTherapySummaryController` | `GET /patient/physical-therapy/summary` | `summary#show` | `200` `#pt-summary` card (or `302` -> `/patient` non-HTMX) | `200` retry card (`FhirDataUnavailableException`); `401` `HX-Redirect` |
| `PatientPhysicalTherapySessionsController` | `GET /patient/physical-therapy/sessions` | `sessions#index` | `200` shell (non-HTMX) / `#pt-sessions` fragment / `?completed=true&page={n}` slice | `200` full-fragment retry banner; `401` `HX-Redirect` |
| `PatientPhysicalTherapySessionsController` | `POST /patient/physical-therapy/sessions` | `sessions#create` | `200` full `#pt-sessions` swap (or `303` -> `/sessions` non-HTMX) | `422` `#new-pt-form` partial with inline errors (swapped via `app.js`) |
| `PatientPhysicalTherapySessionsController` | `GET /patient/physical-therapy/sessions/{sessionId}/edit` | `sessions#edit` | `200` inline edit form partial replacing that card | `404` when missing/unowned |
| `PatientPhysicalTherapySessionsController` | `PATCH /patient/physical-therapy/sessions/{sessionId}` | `sessions#update` | `200` full `#pt-sessions` swap | `422` edit form partial; `404` when missing/unowned |
| `PatientPhysicalTherapySessionsController` | `DELETE /patient/physical-therapy/sessions/{sessionId}` | `sessions#destroy` | `200` full `#pt-sessions` swap | `404` when missing/unowned |
| `PatientPhysicalTherapySessionRatingsController` | `PUT /patient/physical-therapy/sessions/{sessionId}/rating` | `sessions/rating#update` | `200` single manual card (`outerHTML`) + `hx-swap-oob` `#pt-overview-relief` | `422` card with inline error; `404` when missing/unowned |
| `PatientPhysicalTherapySessionRatingsController` | `PUT /patient/physical-therapy/epic-sessions/{fhirAppointmentId}/rating` | `epic_sessions/rating#update` | `200` single Epic card (`outerHTML`) + `hx-swap-oob` `#pt-overview-relief` | `422` card with inline error; `404` when invalid/unowned/non-`fulfilled`/non-PT |

- **Why `hx-swap-oob` on `#pt-overview-relief` for ratings:** Keeps scroll position and expanded pagination intact when adjusting relief on `Visit #2` of page 3, while keeping the top summary card's latest-rated relief stat accurate.
- **Why full `#pt-sessions` swap for manual CRUD:** Adding, changing `visit_date`, or deleting a manual session can change `Visit #N` numbering, page boundaries, `PhysicalTherapyStatus` (`NO_RECORDS` <-> `COMPLETED_ONLY`), and `Previous PT Locations` autocomplete entries — refreshing `#pt-sessions` guarantees 100% consistency.
- **Note on `hx-target` for `422` form swaps:** `app.js` already swaps `422` responses; on `#new-pt-form` (`hx-post="/patient/physical-therapy/sessions"`), `HX-Retarget: #new-pt-form` and `HX-Reswap: outerHTML` response headers on `422` keep the rest of the page intact while replacing just the form with inline validation errors (same pattern for `#edit-pt-form-{id}`). On `422` rating responses, `HX-Retarget` targets the specific card ID.

### 7. External CSP-Safe JavaScript (`src/main/resources/static/js/pt-logging.js`)

Loaded via `layout/patient.jte` (or optional page script parameter passed by `shell.jte`, keeping asset fingerprinting via `${page.assets().url("/js/pt-logging.js")}`) with `defer` and zero inline scripts/handlers. Uses delegated listeners on `document` so it works seamlessly after every HTMX swap:

- **`+ Log Visit` button (`[data-pt-log-cta]`):** Scrolls `#new-pt-form` into view (`smooth`, respecting `prefers-reduced-motion`) and focuses `#new-pt-type`.
- **Location autocomplete (`[data-pt-location-input]` / `[data-pt-location-dropdown]` / `[data-pt-location-option]`):** Shows dropdown on focus, filters pre-rendered options case-insensitively on `input`, sets clinic input and auto-fills `[data-pt-therapist-input]` from `data-therapist` on `mousedown`/`click` (avoiding blur race), closes on `Escape` or outside click.
- **Outcome buttons & slider coupling (`[data-pt-relief-group]`):**
  - Clicking `Improved` enables the range slider (`min=5, max=100, step=5`; defaults to `5` only if currently `0` when toggled) and updates hidden `reliefOutcome`/`reliefPercent` inputs and live `"{n}% better"` label.
  - Clicking `No Change` or `Worse` locks hidden `reliefPercent=0`, disables the slider, sets visual value to `0`, and sets label to `"0% change"` or `"Worse"`.
  - On completed session cards (`[data-pt-rating-form]`), compares current `(outcome, percent)` against `data-initial-outcome` / `data-initial-percent`; shows and enables `[data-pt-save-relief]` only when dirty (re-hiding/disabling if reverted to initial saved state).
- **Two-step inline delete confirmation (`[data-pt-delete-container]`):** Clicking `Delete` hides the initial button and reveals inline `Confirm Delete` (`hx-delete`) and `Cancel`; clicking `Cancel` restores the initial state.

### 8. Package & Template Blueprint

```text
src/main/resources/db/migration/
  V3__create_physical_therapy_logging.sql
  V4__rename_physical_therapy_tables.sql

src/main/resources/static/js/
  pt-logging.js

src/main/java/edu/jefferson/spine/
  audit/
    AuditEventType.java                        (add 4 PT event types)
    AuditService.java                          (add 4 non-PHI allowlist keys)
  physicaltherapy/
    PhysicalTherapyModality.java                            (new, 8 closed enum values incl. UNSURE)
    PhysicalTherapyReliefOutcome.java                       (new, IMPROVED / NO_CHANGE / WORSE)
    PhysicalTherapyReliefRating.java                        (new, validated value record)
    PhysicalTherapySessionSource.java                       (new, EPIC / MANUAL)
    PhysicalTherapyLocationSuggestion.java                  (new, autocomplete suggestion record)
    PhysicalTherapyStatus.java                              (add COMPLETED_ONLY)
    PhysicalTherapyManualSessionEntity.java                 (new, JPA entity + AuditingEntityListener)
    PhysicalTherapyEpicSessionRatingEntity.java             (new, JPA entity + AuditingEntityListener)
    PhysicalTherapyManualSessionRepository.java             (new, Spring Data JPA)
    PhysicalTherapyEpicSessionRatingRepository.java         (new, Spring Data JPA)
    PhysicalTherapyManualSessionInput.java                  (new, validated domain command record)
    PhysicalTherapySessionNotFoundException.java            (new, maps to HTTP 404)
    PhysicalTherapySessionValidationException.java          (new, maps to HTTP 422 if thrown from service)
    PhysicalTherapySession.java                             (extended with source/ids/date/modality/rating)
    PhysicalTherapySummary.java                             (extended with latestReliefRating)
    PhysicalTherapySessions.java                            (extended with latestReliefRating/locations/date bounds)
    PhysicalTherapyRatingUpdateResult.java                  (new, updated session + updated summary relief + counts)
    PhysicalTherapyService.java                (merged reads, autocomplete, CRUD, ownership check)
  web/
    PatientFhirCallContextResolver.java        (expose validated UUID patientUuid)
    PatientPhysicalTherapySummaryController.java
    PatientPhysicalTherapySessionsController.java   (add create/edit/update/destroy)
    PatientPhysicalTherapySessionRatingsController.java (new, manual & epic rating#update)
    PhysicalTherapyManualSessionForm.java                   (new, form binding + bean validation)
    PhysicalTherapyReliefRatingForm.java                    (new, rating form binding)
    presenter/
      PhysicalTherapyPresenter.java            (format merged cards, relief badges, autocomplete)
      PhysicalTherapySessionCardView.java                   (source, ids, edit/delete/rating URLs, relief state)
      PhysicalTherapyLocationSuggestionView.java            (new)
      PhysicalTherapyReliefSummaryView.java                 (new, reusable overview/summary/OOB readout)
      PhysicalTherapySummaryView.java                       (add latestRelief)
      PhysicalTherapySessionsView.java                      (add latestRelief, locationSuggestions, date bounds, modality options)

src/main/jte/
  layout/patient.jte                           (optional extraScript param for /js/pt-logging.js)
  patient/physicalTherapy/
    shell.jte                                  (pass extraScript = "/js/pt-logging.js")
    summary.jte                                (combined count + latestRelief readout)
    fragment.jte                               (overview relief target, active form, merged list)
    logForm.jte                                (new, reusable #new-pt-form partial for 422 swaps)
    editForm.jte                               (new, inline edit card partial)
    sessionCard.jte                            (interactive relief + edit/2-step delete on manual)
    cardWithReliefOob.jte                      (new, updated card + hx-swap-oob #pt-overview-relief)
    completedPage.jte                          (renders merged Epic + manual cards)
    overviewRelief.jte                         (new, reusable #pt-overview-relief readout)
```

## Risks / Trade-offs

- **Risk: `PUT /epic-sessions/{id}/rating` performs a FHIR read for ownership check + OOB summary refresh** -> Mitigation: Only triggered on explicit user tap of `Save Relief` (never on drag), keeps `latestReliefRating` guaranteed accurate across Epic + manual visits, and enforces strict ownership against matched `fulfilled` PT appointments.
- **Risk: Stage 3 `Location` fetching for autocomplete adds FHIR reads when a patient has many distinct PT clinics** -> Mitigation: Deduplicate location IDs and cap to distinct Epic PT clinics (in practice 1–3 locations); `loadCompletedPage` skips autocomplete enrichment completely.
- **Risk: Unrelated `SchemaMigrationTest` assertion checks exact table list** -> Mitigation: Update `SchemaMigrationTest` to expect `physical_therapy_epic_session_ratings` and `physical_therapy_manual_sessions` alongside existing tables and assert all V3 constraints and indexes.
- **Risk: HTMX swaps can break DOM-attached JS listeners or lose blur/click ordering on autocomplete** -> Mitigation: Use delegated listeners on `document` inside `/js/pt-logging.js` and handle autocomplete option selection on `mousedown` (preventing default blur) plus keyboard support.
- **Risk: CSRF / `422` swap targeting on forms inside `#pt-sessions`** -> Mitigation: Return explicit `HX-Retarget` and `HX-Reswap: outerHTML` headers on `422` responses so `app.js` swaps only the offending form or card instead of wiping `#pt-sessions`.
