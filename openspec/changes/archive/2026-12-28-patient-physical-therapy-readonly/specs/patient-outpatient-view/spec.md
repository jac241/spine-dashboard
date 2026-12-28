# Spec Delta

## MODIFIED Requirements

### Requirement: Mobile-First Patient Shell and Demo Care-Phase Switcher
The patient portal SHALL use a dedicated mobile-first layout (`layout/patient.jte`, centered `max-w-md` container) anchored by a Jefferson Deep Navy sticky header. On the top-level `/patient` view, the header SHALL be branded `MyJeffersonHealth` and `Spine Care` (without mentioning "Surgery"), display a sync pill (`MyChart Synced` for Epic sessions, `Demo Mode` for demo persona sessions), omit any header Refresh button (slots auto-load via `hx-trigger="load"` and inline error states retain their HTMX `Try Again` buttons), and include a CSRF-protected Sign Out action (`POST /logout`). On contextual sub-pages (such as `/patient/physical-therapy/sessions`), `layout/patient.jte` SHALL support a contextual detail header (`<-` back link to `/patient`, page title + subtitle, sync pill, and Sign Out, omitting any header Refresh button) and SHALL omit the 3-tab Demo Preview switcher. When `spine.ui.demo-phase-switcher-enabled` is `true` (defaulting to `${spine.demo.enabled:true}` in both `dev` and `prod`, and still independently overridable via `SPINE_UI_DEMO_PHASE_SWITCHER_ENABLED`), the top-level `/patient` header SHALL display a clearly labeled 3-tab Demo Preview switcher (`Demo Mode · Preview Care Phases`) with `Outpatient` active and `Pre-Op` and `Post-Op` disabled and badged `Soon` (no Surgery tab). Rendered pages SHALL contain zero external CDN URLs, comply with strict CSP (no inline `<script>` or `onclick` handlers), and resolve static assets via `PageContext.assets().url(...)`.

#### Scenario: Patient shell uses Spine Care branding, sync pill, refresh, and CSP-safe assets
- **WHEN** an authenticated `ROLE_PATIENT` user loads `GET /patient`
- **THEN** the response renders `layout/patient.jte` branded `MyJeffersonHealth` / `Spine Care` without the word "Surgery" in the header, includes a sync pill matching the session origin (`MyChart Synced` or `Demo Mode`), omits the header Refresh button (relying on `hx-trigger="load"` and inline `Try Again` buttons on error banners), includes a CSRF-protected `POST /logout` form, uses only app-served fingerprinted or dev static assets, and contains no inline scripts or event handlers

#### Scenario: Demo Preview phase switcher follows spine.demo.enabled by default and remains overridable
- **WHEN** `GET /patient` is rendered under `dev` or `prod` with default configuration (`spine.demo.enabled=true`) or `spine.ui.demo-phase-switcher-enabled=true`
- **THEN** the header displays the clearly labeled Demo Preview switcher with 3 tabs (`Outpatient` active, `Pre-Op` disabled with `Soon`, `Post-Op` disabled with `Soon`, and no `Surgery` tab)
- **WHEN** `GET /patient` is rendered with `spine.demo.enabled=false` (or `spine.ui.demo-phase-switcher-enabled=false`)
- **THEN** the Demo Preview switcher is omitted from the rendered HTML

#### Scenario: Contextual sub-page header omits the Demo Preview switcher
- **WHEN** an authenticated patient opens a sub-page using `layout/patient.jte` in contextual mode (such as `/patient/physical-therapy/sessions`)
- **THEN** the header renders the back link to `/patient`, page title and subtitle, sync pill, and Sign Out form (with no header Refresh button), and omits the 3-tab Demo Preview switcher even when `spine.ui.demo-phase-switcher-enabled=true`

### Requirement: Appointment Time Window, Clinic Timezone, and Telehealth Handling
The system SHALL retain appointments whose status is `booked`, `arrived`, or `checked-in` (excluding `cancelled`, `noshow`, `fulfilled`, and `entered-in-error`) and whose effective end time (`Appointment.end`, or `Appointment.start + 60 minutes` when `end` is absent) is strictly after the current `Clock` instant, sorted chronologically ascending by `start`. Display dates and times SHALL be formatted in the configurable clinic timezone (`spine.outpatient.clinic-timezone`, defaulting to `America/New_York`). When `Location.address` has no physical street address or telehealth/virtual indicators are present on the appointment or location, `"Open in Maps"` SHALL be suppressed and `"Video / Telehealth Visit"` SHALL be shown when telehealth is detected. Readable plain-text clinic addresses and phone numbers SHALL always be rendered directly on cards so WebView users are never dependent on external link handlers.

#### Scenario: Same-day visit remains visible until its effective end time passes
- **WHEN** a `booked` or `checked-in` Spine Visit started 30 minutes before the current `Clock` instant and has no explicit `end` time (effective end `start + 60m`)
- **THEN** the visit remains visible on the Spine Visits card
- **WHEN** a Spine Visit's `end` time (or `start + 60m`) has already passed relative to `Clock`
- **THEN** the visit is omitted from upcoming Spine Visits

#### Scenario: Telehealth visit suppresses Open in Maps and shows telehealth label
- **WHEN** a matched Spine Visit indicates video/telehealth or lacks a physical street address
- **THEN** the card omits the `"Open in Maps"` link and displays `"Video / Telehealth Visit"` when telehealth is detected

#### Scenario: Times render in configured clinic timezone
- **WHEN** an appointment starts at a UTC instant during Eastern Standard Time or Eastern Daylight Time
- **THEN** the rendered date, time, phone number, and referral date reflect `America/New_York` (or the configured `spine.outpatient.clinic-timezone`) using tabular label typography (`font-label` with `tabular-nums`, matching the updated Stitch design mockups rather than `font-mono`)

### Requirement: Spine Visits Card, Referral Fallback, PreCheck-In, Coming Soon Roadmap, and Mock Fixtures
For scheduled patients, the **Spine Visits** section SHALL list every upcoming matched visit chronologically with date/time, clinician name and role/specialty (supporting surgeons, PAs, and NPs), clinic name and plain-text street address (when physical), visit type/reason, `"Open in Maps"` (`https://maps.google.com/?q=...` with `target="_blank" rel="noopener noreferrer"`) when a physical street address exists, and `MyChart PreCheck-In` on `booked` visits (rendering calm non-link text *"PreCheck-In available in MyChart"* when `spine.mychart.portal-url` is blank, rendering an external link when configured, and hiding it when `status` is `arrived` or `checked-in`). When zero upcoming Spine Visits exist and one or more active matching spine referrals exist, it SHALL display the most recently authored referral (`authoredOn` descending) with referring clinician, target clinic/provider, and a `"Call to Schedule"` `tel:` button displaying the plain-text phone number (location/clinic phone or configurable `spine.outpatient.scheduling-phone`, defaulting to `1-800-JEFF-NOW` / `18005333669`). When neither visits nor referrals exist, it SHALL render a calm empty state with the configurable `"Call to Schedule"` CTA. Below Spine Visits, the view SHALL render a live `#pt-summary` HTMX slot loaded independently from `GET /patient/physical-therapy/summary` (linking to `/patient/physical-therapy/sessions` across all four PT states), followed by muted **Coming Soon** placeholder cards for **Pain Management** and **Symptom & Pain Mapper** containing brief descriptions and zero fake clinical data. When demo mode reads from the seeded HAPI FHIR R4 demo server, live `SpineVisitClassifier` filtering SHALL produce:
- `Elena Vance` (`mock-elena-vance`): 2 upcoming Spine Visits (`Dr. Marcus Thorne, MD` with physical address + `Maya Patel, PA-C` telehealth) and `Visit Scheduled` banner with zero mention of "surgery", after filtering out Primary Care, PT (upcoming and completed), Pain Management, `cancelled` visits, and non-spine Ophthalmology surgery.
- `Jordan Ellis` (`mock-jordan-ellis`): 0 upcoming Spine Visits and newest active Neurosurgery Spine referral (`Ready to Schedule`), after filtering out the Primary Care visit, excluded Moss-Magee Spine PT referral, and `completed` referral.
- `Robert Chen` (`mock-robert-chen`): `Surgery Scheduled` banner for upcoming spine surgery plus 1 matched pre-op spine visit, after filtering out non-spine Ophthalmology surgery, PT, and Primary Care visits.
- `Maya Brooks` (`mock-maya-brooks`): 1 upcoming Spine Visit (`Dr. Marcus Thorne, MD`) and `Visit Scheduled` banner with zero mention of "surgery", alongside a zero-PT summary state (`Not Scheduled`, `0` visits).

#### Scenario: Scheduled Spine Visits card shows MD and PA visits with PreCheck-In default text after live HAPI filtering
- **WHEN** `Elena Vance` loads `/patient/spine-visits` via the seeded HAPI demo FHIR server with `spine.mychart.portal-url` blank
- **THEN** Primary Care, PT (upcoming and completed), Pain Center, `cancelled`, and Ophthalmology surgery records are filtered out, the banner shows `Visit Scheduled` with no mention of "surgery", Spine Visits renders 2 chronological visits (`Dr. Marcus Thorne, MD` with plain-text address and `"Open in Maps"`, and `Maya Patel, PA-C` telehealth), `"PreCheck-In available in MyChart"` renders as non-link text on `booked` visits, and muted `"Coming Soon"` cards for Pain Management and Symptom & Pain Mapper render below

#### Scenario: Patient home renders live PT summary slot alongside muted Pain and Symptom cards
- **WHEN** an authenticated patient loads `GET /patient` (or non-HTMX `GET /patient/spine-visits`)
- **THEN** the page includes `#pt-summary` wired to `hx-get="/patient/physical-therapy/summary"` (`hx-trigger="load"`) and omits the old muted Physical Therapy placeholder card, while Pain Management and Symptom & Pain Mapper remain muted `"Coming Soon"` cards

#### Scenario: Unscheduled referral card selects newest spine referral after filtering PT and completed referrals
- **WHEN** `Jordan Ellis` loads `/patient/spine-visits` via the seeded HAPI demo FHIR server (or a patient has multiple active matching spine referrals and no upcoming Spine Visits)
- **THEN** the Primary Care appointment, newer PT referral, and `completed` referral are ignored, and Spine Visits displays the newest active Neurosurgery Spine referral with referring clinician, target clinic/provider, and a `"Call to Schedule"` `tel:` link showing the plain-text phone number

#### Scenario: Surgery persona displays Surgery Scheduled banner after filtering non-spine surgery and PT noise
- **WHEN** `Robert Chen` loads `/patient/spine-visits` via the seeded HAPI demo FHIR server
- **THEN** the banner shows `Surgery Scheduled` for the upcoming spine surgery, ignores the Ophthalmology surgery, and displays the matched pre-op spine visit while filtering out PT and Primary Care appointments

#### Scenario: No-PT persona displays scheduled Spine Visit alongside empty PT summary
- **WHEN** `Maya Brooks` loads `/patient` and its HTMX slots via the seeded HAPI demo FHIR server
- **THEN** Spine Visits renders 1 upcoming Spine Visit (`Dr. Marcus Thorne, MD`) with `Visit Scheduled` and `#pt-summary` displays `Not Scheduled` with `0` visits and a link to `/patient/physical-therapy/sessions`

#### Scenario: Empty state still gives patients a scheduling phone CTA
- **WHEN** a patient has zero upcoming Spine Visits and zero active matching spine referrals
- **THEN** the Spine Visits section displays a calm empty state with the configurable `"Call to Schedule"` `tel:` link and plain-text phone number

#### Scenario: Configured MyChart portal URL turns PreCheck-In into an external link only for booked visits
- **WHEN** `spine.mychart.portal-url` is configured and a Spine Visit has status `booked`
- **THEN** PreCheck-In renders as an external link (`target="_blank" rel="noopener noreferrer"`) to the configured URL
- **WHEN** a Spine Visit has status `arrived` or `checked-in`
- **THEN** PreCheck-In is hidden
