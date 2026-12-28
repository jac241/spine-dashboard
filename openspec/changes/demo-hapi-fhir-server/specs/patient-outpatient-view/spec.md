# Spec Delta

## MODIFIED Requirements

### Requirement: Concurrent Live Epic FHIR R4 Outpatient Read Strategy
All outbound outpatient FHIR reads SHALL route through a single `FhirOutpatientGateway` implementation (`HapiFhirOutpatientGateway`) — never directly from controllers and without duplicate mock gateway implementations or service-level `switch`/`ObjectProvider` wiring. `FhirOutpatientGateway` SHALL expose five focused single-resource/search operations (`fetchAppointments`, `fetchPractitioner`, `fetchPractitionerRoles`, `fetchLocation`, `fetchActiveReferrals`), each accepting an immutable `FhirCallContext` (`FhirCallContext.epic(bearerToken)` or `FhirCallContext.demo()`). `HapiFhirOutpatientGateway` SHALL construct lightweight per-call `IGenericClient` instances via `FhirClientFactory` (`spine.fhir.base-url` with `BearerTokenAuthInterceptor` for `EPIC`; `spine.demo.fhir-base-url` with no `Authorization` header for `DEMO`), extract bundle resources via `BundleUtil.toListOfResourcesOfType(...)` (safely ignoring Epic `OperationOutcome` entries inside search `Bundle`s), map HTTP `404` on single-resource reads (`Practitioner`, `Location`) to `Optional.empty()`, and map HTTP `401` to `FhirUnauthorizedException`. `OutpatientCareService` SHALL inject a single `FhirOutpatientGateway` bean via a single constructor, accept `FhirCallContext` per request, pass it explicitly into JDK 27 `StructuredTaskScope` (JEP 533) virtual threads, and run the three concurrent stages with scoped timeouts (`fhirProperties.socketTimeout()`) and `Joiner.awaitAllSuccessfulOrThrow(...)`:
- Stage 1: Concurrently fetch `GET /Appointment?patient={id}&service-category=appointment&status=booked,arrived,checked-in&date=ge{today}` and `GET /Appointment?patient={id}&service-category=surgery&status=booked,arrived,checked-in&date=ge{today}`, using the clinic timezone date for `{today}`.
- Stage 2: For unique practitioner references across Stage 1 candidate appointments, concurrently fetch both `GET /Practitioner/{id}` and `GET /PractitionerRole?practitioner={id}` (deduplicated per practitioner ID), falling back to `participant.actor.display` if `Practitioner.Read` returns `Optional.empty()` (HTTP `404`) or omits a name.
- Stage 3: Run `SpineVisitClassifier` and the `Clock` window filter first; if one or more upcoming Spine Visits match, concurrently fetch `GET /Location/{id}` (deduplicated per location ID) only for matched Spine Visits; if zero upcoming Spine Visits match, call `GET /ServiceRequest?patient={id}&status=active` to detect an active spine referral.

HTTP `404` single-resource reads (`Optional.empty()`) and `OperationOutcome` bundle warning entries SHALL be handled cleanly without failing the page, while any HTTP `401` cancels siblings and propagates as `FhirUnauthorizedException` and any other failed or timed-out stage call cancels siblings and raises `OutpatientDataUnavailableException` (rendering the calm inline `Try Again` banner).

#### Scenario: Stage 1 and Stage 2 run concurrently with deduplicated provider reads
- **WHEN** a patient has two upcoming appointments with the same practitioner and one additional appointment with a second practitioner
- **THEN** `OutpatientCareService` uses `StructuredTaskScope` to query `service-category=appointment` and `service-category=surgery` concurrently in Stage 1, and invokes `fetchPractitioner` and `fetchPractitionerRoles` exactly once per unique practitioner ID in Stage 2

#### Scenario: Stage 3 location reads run only for matched Spine Visits
- **WHEN** a patient's appointment search returns one PCP appointment, one PT appointment, and one matched Spine Visit at distinct locations
- **THEN** `fetchLocation` (`GET /Location/{id}`) is invoked only for the matched Spine Visit's location and not for the PCP or PT locations

#### Scenario: Stage 3 ServiceRequest query is skipped when Spine Visits exist and runs when empty
- **WHEN** at least one upcoming appointment matches the Spine Visit rules
- **THEN** `fetchActiveReferrals` (`GET /ServiceRequest`) is not called
- **WHEN** zero upcoming appointments match the Spine Visit rules
- **THEN** `fetchActiveReferrals` (`GET /ServiceRequest?patient={id}&status=active`) is queried to detect an active spine referral

#### Scenario: 404 single-resource reads and OperationOutcome entries succeed; non-401 stage errors fail fast
- **WHEN** a search `Bundle` includes an Epic `OperationOutcome` warning entry or a single-resource `Practitioner`/`Location` read returns HTTP `404`
- **THEN** `HapiFhirOutpatientGateway` safely ignores `OperationOutcome` entries and maps `404` single-resource reads to `Optional.empty()` so `OutpatientCareService` completes the outpatient view (falling back to `participant.actor.display` for missing practitioner names)
- **WHEN** any concurrent stage sub-call fails with a non-`401` error (such as HTTP `500`/`503`) or times out
- **THEN** `Joiner.awaitAllSuccessfulOrThrow(...)` cancels in-flight siblings and throws `OutpatientDataUnavailableException`, rendering the calm inline `Try Again` banner

#### Scenario: HTTP 401 in any sub-call cancels siblings immediately and invalidates session
- **WHEN** any concurrent sub-call (`Practitioner`, `PractitionerRole`, `Location`, `ServiceRequest`, or `surgery` search) returns HTTP `401`
- **THEN** the `StructuredTaskScope` `Joiner` cancels in-flight sibling subtasks immediately and throws `FhirUnauthorizedException` directly to invalidate the user's session

#### Scenario: Single HAPI gateway routes Epic and Demo contexts independently via FhirClientFactory
- **WHEN** `OutpatientCareService` is invoked with `FhirCallContext.epic(token)` vs. `FhirCallContext.demo()` on the same server instance
- **THEN** `EPIC` executes all 3 stages against `spine.fhir.base-url` with a bearer token and `DEMO` executes all 3 stages against `spine.demo.fhir-base-url` with no `Authorization` header through the single `HapiFhirOutpatientGateway`

### Requirement: Spine Visits Card, Referral Fallback, PreCheck-In, Coming Soon Roadmap, and Mock Fixtures
For scheduled patients, the **Spine Visits** section SHALL list every upcoming matched visit chronologically with date/time, clinician name and role/specialty (supporting surgeons, PAs, and NPs), clinic name and plain-text street address (when physical), visit type/reason, `"Open in Maps"` (`https://maps.google.com/?q=...` with `target="_blank" rel="noopener noreferrer"`) when a physical street address exists, and `MyChart PreCheck-In` on `booked` visits (rendering calm non-link text *"PreCheck-In available in MyChart"* when `spine.mychart.portal-url` is blank, rendering an external link when configured, and hiding it when `status` is `arrived` or `checked-in`). When zero upcoming Spine Visits exist and one or more active matching spine referrals exist, it SHALL display the most recently authored referral (`authoredOn` descending) with referring clinician, target clinic/provider, and a `"Call to Schedule"` `tel:` button displaying the plain-text phone number (location/clinic phone or configurable `spine.outpatient.scheduling-phone`, defaulting to `1-800-JEFF-NOW` / `18005333669`). When neither visits nor referrals exist, it SHALL render a calm empty state with the configurable `"Call to Schedule"` CTA. Below Spine Visits, the view SHALL render muted **Coming Soon** placeholder cards for **Physical Therapy**, **Pain Management**, and **Symptom & Pain Mapper** containing brief descriptions and zero fake clinical data. When demo mode reads from the seeded HAPI FHIR R4 demo server, live `SpineVisitClassifier` filtering SHALL produce:
- `Elena Vance` (`mock-elena-vance`): 2 upcoming Spine Visits (`Dr. Marcus Thorne, MD` with physical address + `Maya Patel, PA-C` telehealth) and `Visit Scheduled` banner with zero mention of "surgery", after filtering out Primary Care, PT, Pain Management, `cancelled` visits, and non-spine Ophthalmology surgery.
- `Jordan Ellis` (`mock-jordan-ellis`): 0 upcoming Spine Visits and newest active Neurosurgery Spine referral (`Ready to Schedule`), after filtering out the Primary Care visit, excluded Moss-Magee Spine PT referral, and `completed` referral.
- `Robert Chen` (`mock-robert-chen`): `Surgery Scheduled` banner for upcoming spine surgery plus 1 matched pre-op spine visit, after filtering out non-spine Ophthalmology surgery, PT, and Primary Care visits.

#### Scenario: Scheduled Spine Visits card shows MD and PA visits with PreCheck-In default text after live HAPI filtering
- **WHEN** `Elena Vance` loads `/patient/spine-visits` via the seeded HAPI demo FHIR server with `spine.mychart.portal-url` blank
- **THEN** Primary Care, PT, Pain Center, `cancelled`, and Ophthalmology surgery records are filtered out, the banner shows `Visit Scheduled` with no mention of "surgery", Spine Visits renders 2 chronological visits (`Dr. Marcus Thorne, MD` with plain-text address and `"Open in Maps"`, and `Maya Patel, PA-C` telehealth), `"PreCheck-In available in MyChart"` renders as non-link text on `booked` visits, and muted `"Coming Soon"` cards render below

#### Scenario: Unscheduled referral card selects newest spine referral after filtering PT and completed referrals
- **WHEN** `Jordan Ellis` loads `/patient/spine-visits` via the seeded HAPI demo FHIR server (or a patient has multiple active matching spine referrals and no upcoming Spine Visits)
- **THEN** the Primary Care appointment, newer PT referral, and `completed` referral are ignored, and Spine Visits displays the newest active Neurosurgery Spine referral with referring clinician, target clinic/provider, and a `"Call to Schedule"` `tel:` link showing the plain-text phone number

#### Scenario: Surgery persona displays Surgery Scheduled banner after filtering non-spine surgery and PT noise
- **WHEN** `Robert Chen` loads `/patient/spine-visits` via the seeded HAPI demo FHIR server
- **THEN** the banner shows `Surgery Scheduled` for the upcoming spine surgery, ignores the Ophthalmology surgery, and displays the matched pre-op spine visit while filtering out PT and Primary Care appointments

#### Scenario: Empty state still gives patients a scheduling phone CTA
- **WHEN** a patient has zero upcoming Spine Visits and zero active matching spine referrals
- **THEN** the Spine Visits section displays a calm empty state with the configurable `"Call to Schedule"` `tel:` link and plain-text phone number

#### Scenario: Configured MyChart portal URL turns PreCheck-In into an external link only for booked visits
- **WHEN** `spine.mychart.portal-url` is configured and a Spine Visit has status `booked`
- **THEN** PreCheck-In renders as an external link (`target="_blank" rel="noopener noreferrer"`) to the configured URL
- **WHEN** a Spine Visit has status `arrived` or `checked-in`
- **THEN** PreCheck-In is hidden
