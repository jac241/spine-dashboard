# Design

## Context

`SpineVisitClassifier` (230 lines) and `PhysicalTherapyVisitClassifier` (234 lines) duplicate nearly identical matcher compilation, ID checks, department/specialty/serviceType/practitioner checks, exclusion checks, referral checks, and telehealth checks. Two verified behavioral differences exist between them:
- `SpineVisitClassifier` inspects `role.specialties()` only in specialty matching and `appointment.serviceTypes()` only in service-type matching.
- `PhysicalTherapyVisitClassifier` inspects both `role.specialties()` and `role.roles()` in specialty matching, and both `appointment.serviceTypes()` and `appointment.appointmentType()` in service-type matching.

Similarly, `OutpatientCareService` and the planned `PainVisitService` execute the exact same 3-stage upcoming-visit + conditional-referral enrichment flow, and `spineVisits/list.jte` and `physicalTherapy/sessionCard.jte` duplicate the exact same upcoming clinic visit card markup.

## Goals / Non-Goals

**Goals:**
- Eliminate ~400 lines of duplicated classifier, pipeline, and JTE markup before introducing Pain Management Visits (Change 1).
- Preserve 100% behavioral compatibility for Spine Visits and Physical Therapy (routes, classification edge cases, property names, and rendered markup/data attributes).
- Maintain strict ArchUnit, JSpecify `@NullMarked`, NullAway, Spotless, CSP, and Javadoc provenance rules.

**Non-Goals:**
- Changing any classification keyword defaults or cross-domain PM&R exclusions (deferred to Change 1 so this refactor stays purely behavior-preserving).
- Modifying `PhysicalTherapyService`'s completed-session merge/pagination/manual-logging pipeline beyond reusing shared classifier/card helpers.
- Altering any URL, database table, or `application.properties` key name.

## Decisions

### 1. `FhirVisitClassificationRules` + `FhirVisitClassifier` in `edu.jefferson.spine.fhir`
- Introduce immutable record `FhirVisitClassificationRules` holding the 9 normalized lists (`departmentNames`, `locationIds`, `specialties`, `serviceTypes`, `practitionerIds`, `practitionerNames`, `referralKeywords`, `exclusions`, `telehealthKeywords`) with defensive trimming/blank-filtering.
- Introduce `FhirVisitClassifier` with an immutable options record (or flags) `MatchOptions(boolean includeRoleTitlesInSpecialty, boolean includeAppointmentTypeInServiceType)`:
  - `SpineVisitClassifier` delegates with `MatchOptions(false, false)`.
  - `PhysicalTherapyVisitClassifier` delegates with `MatchOptions(true, true)`.
  - Future `PainManagementVisitClassifier` (Change 1) will delegate with `MatchOptions(true, true)` (or its configured choice) without duplicating matching code.
- Preserve existing `@ConfigurationProperties` binding in `OutpatientProperties` and `PhysicalTherapyProperties` by mapping their nested `Classification` records to `FhirVisitClassificationRules` (via a `toRules()` method) so Spring Boot property binding and existing unit tests require zero key/signature churn.

### 2. Shared Upcoming-Visit & Conditional-Referral Enrichment Helper
- Add a focused reusable method/result on `FhirAppointmentLoader` (or a small package-friendly collaborator `FhirUpcomingVisitPipeline` in `edu.jefferson.spine.fhir` using `FhirAppointmentLoader` + `FhirAppointments`) that:
  1. Accepts `fhirPatientId`, `callContext`, `clinicToday`, `now`, `FhirVisitClassifier`, and `fallbackTeamName`.
  2. Runs Stage 1 (`Appointment` active upcoming search), Stage 2 (deduplicated `Practitioner`/`PractitionerRole` + pre-filter), and Stage 3 (`Location` fetch + re-filter for matched visits, or `ServiceRequest?status=active` fallback when matched upcoming visits are empty).
  3. Maps resolved `ClinicianVisit` / `ActiveReferral` domain-neutral DTOs using existing `FhirAppointments.resolveClinicianName`, `resolveRoleOrSpecialty`, `resolveClinicName`, and `firstNonBlank`.
- Keep `OutpatientCareService`'s concurrent `appointment` + `surgery` Stage 1 fetch intact by reusing the Stage 2/3/mapping helper methods rather than issuing a separate `surgery` call in the generic single-category helper.

### 3. Shared JTE Partial: `patient/components/upcomingVisitCard.jte`
- Extract the common clinic visit card markup shared by `patient/spineVisits/list.jte` and `patient/physicalTherapy/sessionCard.jte` into `src/main/jte/patient/components/upcomingVisitCard.jte`.
- Accept flat display parameters (or a small immutable `UpcomingVisitCardModel` record in `edu.jefferson.spine.web.presenter`) plus optional `String cardMarker = "visit-card"` so existing Jsoup selectors (`[data-visit-card]` on Spine Visits and `[data-pt-upcoming-card]` on PT) stay intact with zero test breakage.
- Maintain `font-label` + `tabular-nums`, plain-text street address, `tel:` link, telehealth pill, `Open in Maps`, and `MyChart PreCheck-In` conventions, with zero inline scripts or `on*` handlers.

## Risks / Trade-offs

- **Subtle matching regression on `role.roles()` or `appointment.appointmentType()`:** Mitigated via explicit `MatchOptions` and running existing `SpineVisitClassifierTest` and `PhysicalTherapyVisitClassifierTest` unchanged (plus unit tests for `FhirVisitClassifier`).
- **Over-abstracting `OutpatientCareService` surgery handling:** Mitigated by keeping `OutpatientCareService`'s dual `clinic` + `surgery` Stage 1 fork explicit and sharing Stage 2/3 enrichment and visit-card mapping helpers.
- **Template selector churn:** Mitigated by parameterizing the `data-*` attribute (`data-visit-card` vs `data-pt-upcoming-card`).

## Open Decisions to Refine Before Apply

None — this is a behavior-preserving prerequisite refactor agreed during grilling Round 2 (Q8 Option A).
