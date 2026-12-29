# Proposal

## Why

Patients exploring the Outpatient Spine Care portal currently see a muted **Pain Management — Coming Soon** placeholder card and cannot inspect their upcoming Jefferson Pain Center or PM&R injection visits or active pain management referrals from Epic. Delivering a focused, read-only Pain Management Visits slice first establishes the contextual sub-page shell, cross-domain PM&R routing, and `/patient` summary slot before layering on `Procedure`, `MedicationRequest`, and local PostgreSQL logging in subsequent changes.

## What Changes

- Add a **read-only Pain Management Visits & Referrals** experience reusing existing Phase 1 read-only OAuth2 scopes and the existing 5-method `FhirOutpatientGateway` (zero new gateway methods and zero Flyway/PostgreSQL migrations):
  - Add `PainManagementProperties` (`spine.outpatient.pain.*`: `scheduling-phone=1-800-JEFF-NOW`, `scheduling-phone-href=18005333669`, and `classification.*` rules including `Pain Management`, `Pain Center`, `Pain Medicine`, `Pain Clinic`, `Interventional Pain`, `Pain`, `PM&R`, `PMR`, `Physical Medicine`, `Physiatry` while omitting raw `Anesthesiology`, with higher-precedence exclusions `Physical Therapy`, `PT`, `Occupational Therapy`, `OT`, `Pre-Admission`, `PAT`, `Palliative`, `Hospice`, `Obstetric`).
  - Add `@NullMarked` package `edu.jefferson.spine.painmanagement` with `PainManagementVisitClassifier` (delegating to Change 0's `FhirVisitClassifier`), `PainVisitService` (upcoming visits only, `status=booked,arrived,checked-in`, `date=ge{today}`, conditional `ServiceRequest?status=active` fallback), and pure domain records (`PainVisitStatus`, `PainVisit`, `PainReferral`, `PainVisitsSummary`, `PainVisitsOverview`).
- Align cross-domain PM&R exclusions so PM&R injection visits route exclusively to Pain Management:
  - Add `PM&R`, `PMR`, `Physical Medicine`, `Physiatry` to Spine Visits' default exclusions (`OutpatientProperties` + `application.properties`).
  - Add `PMR`, `Physiatry` to Physical Therapy's default exclusions (`PhysicalTherapyProperties` + `application.properties`).
- Add three Rails-style `ROLE_PATIENT` controllers using `PatientFhirCallContextResolver` (server-side identity only, ignoring client `patientId`):
  - `GET /patient/pain-management` (`PatientPainManagementController#show`): instant contextual sub-page shell (`layout/patient.jte` with `contextualHeader = true`, `backUrl = "/patient"`, no 3-tab Demo Preview switcher, zero FHIR calls), `#pain-visits` HTMX skeleton (`hx-trigger="load"` + calm `<noscript>` fallback link to `/patient`), and two muted `Coming Soon` cards below for `Procedures & Injections` and `Medications Tried` (zero fake clinical data).
  - `GET /patient/pain-management/visits` (`PatientPainVisitsController#index`): returns `#pain-visits` HTMX fragment on `HX-Request: true` (strictly read-only, no disabled `+ Outside Visit` button yet), or `302` redirects to `/patient/pain-management` on direct non-HTMX navigation.
  - `GET /patient/pain-management/summary` (`PatientPainManagementSummaryController#show`): returns `#pain-management-summary` HTMX card on `HX-Request: true` (visits/referral-focused, zero placeholder procedure/med counts, linking to `/patient/pain-management`), or `302` redirects to `/patient` on direct non-HTMX navigation.
- Replace the muted Pain Management card in `patient/components/comingSoonCards.jte` with the live parallel `#pain-management-summary` HTMX slot on `patient/index.jte` and `patient/spineVisits/index.jte` (leaving only `Symptom & Pain Mapper` muted).
- Expand `Jordan Ellis` in `DemoFhirSeedBundleBuilder` with 1 active Pain Management `ServiceRequest` referral and 1 `completed` Pain referral noise record so Demo Mode demonstrates all three visit states (`Elena Vance`: `Visit Scheduled`, `Jordan Ellis`: `Ready to Schedule`, `Robert Chen` / `Maya Brooks`: `Not Scheduled`).

## Capabilities

### New Capabilities

- `patient-pain-management`: Contextual Pain Management sub-page shell, live `/patient` summary slot, read-only upcoming Pain Management / PM&R visits and conditional active referral fallback, multi-visit chronology and badges, strict read-only fidelity, and cross-domain classification rules.

### Modified Capabilities

- `patient-outpatient-view`: Replace the muted Pain Management placeholder card with the live `#pain-management-summary` HTMX slot (leaving only `Symptom & Pain Mapper` muted) and add `PM&R`, `PMR`, `Physical Medicine`, and `Physiatry` to Spine Visits' default exclusions.
- `patient-physical-therapy`: Add `PMR` and `Physiatry` to Physical Therapy's default exclusions (alongside existing `Physical Medicine` and `PM&R`).
- `demo-fhir-server`: Add 1 active Pain Management `ServiceRequest` referral and 1 `completed` Pain referral noise record to `Jordan Ellis` (`mock-jordan-ellis`) while keeping `Elena Vance`'s existing upcoming `Jefferson Pain Center` visit intact.

## Impact

- **Config:** New `PainManagementProperties`; updated `OutpatientProperties`, `PhysicalTherapyProperties`, `src/main/resources/application.properties`, and `src/main/resources/messages.properties`.
- **Domain (`edu.jefferson.spine.painmanagement`):** New `@NullMarked` package with `PainManagementVisitClassifier`, `PainVisitService`, and pure domain records.
- **Demo fixtures (`edu.jefferson.spine.fhir`):** Updated `DemoFhirSeedBundleBuilder` (2 referrals for Jordan Ellis; zero changes to Spine/PT counts or assertions).
- **Web & presenters (`edu.jefferson.spine.web`, `edu.jefferson.spine.web.presenter`):** New `PatientPainManagementController`, `PatientPainVisitsController`, `PatientPainManagementSummaryController`, `PainManagementPresenter`, and immutable view models.
- **Templates (`src/main/jte/patient/`):** New `painManagement/{shell,summary,visits}.jte`; updated `index.jte`, `spineVisits/index.jte`, and `components/comingSoonCards.jte`.
- **Tests:** Unit (`PainManagementPropertiesTest`, `PainManagementVisitClassifierTest`, `PainVisitServiceTest`), updated `SpineVisitClassifierTest`, `PhysicalTherapyVisitClassifierTest`, `DemoFhirSeedBundleBuilderTest`, `PatientOutpatientRequestTest`, and new `PatientPainManagementRequestTest`.
- **Database:** Zero Flyway migrations and zero schema changes.
