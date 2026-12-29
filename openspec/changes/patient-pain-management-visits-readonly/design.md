# Design

## Context

Builds directly on `extract-shared-fhir-visit-pipeline` (Change 0). All Pain Management read-only visit requirements were settled during grilling Rounds 1 and 2:
- `GET /patient/pain-management` uses a multi-slot architecture (like `/patient`) because Changes 2 and 3 will add independent `#pain-procedures` and `#pain-medications` slots alongside `#pain-visits`.
- Existing `EpicOAuth2Config.PHASE_1_READ_ONLY_SCOPES` already authorizes `patient/Appointment.read`, `patient/Practitioner.read`, `patient/PractitionerRole.read`, `patient/Location.read`, `patient/ServiceRequest.read` (plus `Procedure` and `MedicationRequest` for later changes).
- `DemoFhirSeedBundleBuilder` already seeds `Jefferson Pain Center`, `Dr. Priya Nair, MD`, and `Elena Vance`'s upcoming Pain appointment (`mock-appt-elena-pain`).

## Goals / Non-Goals

**Goals:**
- Instant WebView first paint on `/patient/pain-management` with independent `#pain-visits` and `#pain-management-summary` HTMX slots.
- Clean cross-domain routing so PM&R / Physiatry injection appointments route strictly to Pain Management and never leak into Spine Visits or Physical Therapy.
- Zero duplication of FHIR matching, Stage 2/3 enrichment, token resolution, or clinic card markup.
- Strictly read-only presentation with zero fake procedure/medication counts and zero disabled write buttons.

**Non-Goals:**
- Reading `Procedure` (Change 2) or `MedicationRequest` (Change 3).
- Completed/past Pain Management appointment history (`fulfilled` appointments).
- Local PostgreSQL tables, Flyway migrations, or manual outside-visit logging (Change 4).

## Decisions

### 1. Multi-Slot Shell & Rails-Style Endpoints
- `PatientPainManagementController` (`@RequestMapping("/patient/pain-management")`): `GET` `#show` returns `patient/painManagement/shell.jte` (contextual header, `#pain-visits` skeleton carrying `hx-get="/patient/pain-management/visits" hx-trigger="load"`, muted `Coming Soon` cards for `Procedures & Injections` and `Medications Tried`). Zero outbound FHIR calls.
- `PatientPainVisitsController` (`@RequestMapping("/patient/pain-management/visits")`): `GET` `#index` returns `patient/painManagement/visits.jte` for `HX-Request: true`, or `redirect:/patient/pain-management` otherwise.
- `PatientPainManagementSummaryController` (`@RequestMapping("/patient/pain-management/summary")`): `GET` `#show` returns `patient/painManagement/summary.jte` for `HX-Request: true`, or `redirect:/patient` otherwise.
- All three resolve identity and `FhirCallContext` strictly via `PatientFhirCallContextResolver`.

### 2. `PainManagementProperties` & Cross-Domain Exclusions
- Bind `PainManagementProperties` at `spine.outpatient.pain.*` with `schedulingPhone` (`1-800-JEFF-NOW`), `schedulingPhoneHref` (`18005333669`), and `classification` (reusing `FhirVisitClassificationRules` or mapping via `toRules()`):
  - **Inclusions:** `Pain Management`, `Pain Center`, `Pain Medicine`, `Pain Clinic`, `Interventional Pain`, `Pain`, `PM&R`, `PMR`, `Physical Medicine`, `Physiatry`.
  - **Exclusions (higher precedence):** `Physical Therapy`, `PT`, `Occupational Therapy`, `OT`, `Pre-Admission`, `PAT`, `Palliative`, `Hospice`, `Obstetric`.
  - Raw `Anesthesiology` is intentionally excluded from defaults to avoid surgical anesthesia / PAT false positives.
- Update `OutpatientProperties` + `application.properties` exclusions to append `PM&R`, `PMR`, `Physical Medicine`, `Physiatry`.
- Update `PhysicalTherapyProperties` + `application.properties` exclusions to append `PMR`, `Physiatry` (keeping existing `Physical Medicine`, `PM&R`).

### 3. `PainVisitService` Pipeline (Upcoming Only)
- Reuses Change 0's shared upcoming-visit + conditional-referral helper via `FhirAppointmentLoader` (`service-category=appointment`, `status=booked,arrived,checked-in`, `date=ge{today}` in clinic timezone, effective end strictly after `Clock`, ascending).
- `ServiceRequest?patient={id}&status=active` queried only when zero matched upcoming Pain visits exist.
- `PainVisitStatus`: `VISIT_SCHEDULED`, `READY_TO_SCHEDULE`, `NOT_SCHEDULED`.
- Both `loadVisits(...)` and `loadSummary(...)` reuse the same pipeline (with `loadSummary` optionally fetching `Location` only for the earliest matched upcoming visit to keep `/patient` fast).

### 4. Multi-Visit & Summary Presentation
- `PainManagementPresenter` formats domain models via `ClinicalDisplayFormatter` and `PainManagementProperties`:
  - `#pain-visits`: heading `Next Pain Visit` when 1 visit, `Upcoming Pain Visits` with count badge when `> 1`; renders each visit via shared `patient/components/upcomingVisitCard.jte` (`data-pain-visit-card`).
  - `#pain-management-summary`: badge `Visit Scheduled` (1 visit) or `N Scheduled` (`> 1`), highlights earliest visit's date/time, clinician, and clinic; or `Ready to Schedule` + referral + `Call to Schedule` `tel:`; or `Not Scheduled` + calm empty copy; links to `/patient/pain-management`. Zero procedure/med counts.

### 5. Demo Fixtures (`DemoFhirSeedBundleBuilder`)
- Add `mock-ref-jordan-pain-active` (`status=active`, `Pain Management`, targeting `Jefferson Pain Center`, authored `-2d`) and `mock-ref-jordan-pain-completed` (`status=completed`, `Pain Management`, authored `-28d`) for `Jordan Ellis`.
- Verify neither referral matches `SpineVisitClassifier` or `PhysicalTherapyVisitClassifier` because both exclude `Pain Management`.

### 6. Blueprint
```text
src/main/java/edu/jefferson/spine/
  config/PainManagementProperties.java
  painmanagement/
    package-info.java (@NullMarked)
    PainManagementVisitClassifier.java
    PainVisitService.java
    PainVisitStatus.java
    PainVisit.java
    PainReferral.java
    PainVisitsOverview.java
    PainVisitsSummary.java
  web/
    PatientPainManagementController.java
    PatientPainVisitsController.java
    PatientPainManagementSummaryController.java
  web/presenter/
    PainManagementPresenter.java
    PainVisitCardView.java (or shared UpcomingVisitCardView)
    PainReferralView.java
    PainVisitsView.java
    PainManagementSummaryView.java
src/main/jte/patient/painManagement/
  shell.jte
  visits.jte
  summary.jte
```

## Risks / Trade-offs

- **Three parallel HTMX calls on `/patient` load (`#spine-visits`, `#pt-summary`, `#pain-management-summary`):** Mitigated because each runs independently with calm per-slot error banners and HTTP keep-alive; slowness in Pain never blocks Spine Visits or PT.
- **Broad `"Pain"` keyword matching false positives (e.g., `"Chest Pain"` ED/Cardiology follow-up):** Mitigated by higher-precedence exclusions and configurable exact ID overrides; can be tightened via `application.properties` if observed against Jefferson's live Epic tenant.
- **Note on `"completed"` referral noise in HAPI:** `ServiceRequest?status=active` excludes it server-side, and `PainVisitService` / `FhirAppointments.selectNewestActiveReferral` also filters `status=active` defensively.

## Open Decisions to Refine Before Apply

None — all decisions were settled in grilling Rounds 1 and 2 (Q1–Q10).
