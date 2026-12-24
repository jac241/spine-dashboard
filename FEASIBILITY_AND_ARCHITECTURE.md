# Spine Surgery Dashboard — Feasibility & Architecture Assessment

**Target Institution:** Jefferson Health / Thomas Jefferson University Hospital (MyJeffersonHealth / Epic)  
**Assessment Date:** December 21, 2026  
**Source Mockups:** Google Stitch project *Spine Surgery Dashboard* (`12217625702163020918`) — 11 screens saved in `screens/`, styled with [tailwind.config.js](tailwind.config.js) and documented in [DESIGN.md](DESIGN.md)

---

## 1. Executive Summary & Hybrid Architecture Verdict

**Yes — this project is feasible with Java + Spring Boot + HAPI FHIR**, which is a strong, production-proven stack for Epic FHIR integrations and aligns directly with backend technologies Jefferson Health lists in its engineering job postings.

> **Core architectural reality:** Plan for a **hybrid backend (Epic FHIR R4 + your own relational database such as PostgreSQL or SQL Server)**, not Epic-only storage.

- **~70% of the screens' read data** maps cleanly to Jefferson Health's live production Epic FHIR R4 API.
- **App-specific spine workflows** — interactive body symptom map drawings, PT relief percentages, medication efficacy ratings, outside PACS chasing, and milestone/guideline templates — belong in your own Spring Boot database (with selective write-backs to Epic where appropriate).
- **Several action buttons** — MyChart "Do Not Come In" alerts, visit rescheduling, live OR status tracking, and multi-patient clinic rosters — require capabilities outside standard patient-scoped FHIR R4 (e.g., Epic proprietary APIs, HL7 v2 feeds via Cloverleaf, Epic Patient Lists, or native MyChart/Hyperspace workflows).

---

## 2. Jefferson Health Live Production Epic FHIR R4 Audit

The following details were verified directly from Jefferson Health's public discovery endpoints on December 21, 2026:

- **FHIR R4 Base URL:** `https://fhir.jefferson.edu/FHIRProxy/api/FHIR/R4`
- **SMART Config:** `https://fhir.jefferson.edu/FHIRProxy/api/FHIR/R4/.well-known/smart-configuration`
- **Server / Software:** *Thomas Jefferson University Hospital FHIR Server* — **Epic May 2026** (release date `2026-12-01`)
- **FHIR Version / Profiles:** `4.0.1` | `us-core-server|6.1.0` | `bulk-data`
- **OAuth2 Issuer:** `https://fhir.jefferson.edu/FHIRProxy/oauth2`
- **Auth & SMART Capabilities:**
  - Launch modes: `launch-ehr`, `launch-standalone`
  - Contexts: `context-banner`, `context-style`, `context-ehr-patient`, `context-ehr-encounter`, `context-standalone-patient`
  - Permissions & SSO: `permission-patient`, `permission-user`, `permission-offline`, `permission-v1`, `permission-v2`, `sso-openid-connect`
  - Client auth & grant types: `authorization_code`, `refresh_token`, `client_credentials`, `urn:ietf:params:oauth:grant-type:jwt-bearer`, `urn:ietf:params:oauth:grant-type:token-exchange`, `private_key_jwt`, PKCE (`S256`)
- **Bulk Data Operation:** `Group/$group-export`
- **Total Exposed R4 Resources:** **59**

### Writable Resources Exposed in CapabilityStatement

| Resource | Interactions | Practical Note / Caveat |
|---|---|---|
| `AllergyIntolerance` | `create`, `read`, `search-type` | — |
| `BodyStructure` | `create`, `read`, `search-type`, `update` | Epic primarily uses this for oncology/lesions rather than freehand pain maps |
| `Communication` | `create`, `read`, `search-type` | **Important:** Epic's `Communication.Create` is *Community Resource (SDOH)* — **not** general MyChart patient messaging |
| `ConceptMap` | `create`, `read` | — |
| `Condition` | `create`, `read`, `search-type` | — |
| `DiagnosticReport` | `read`, `search-type`, `update` | — |
| `DocumentReference` | `create`, `read`, `search-type`, `update` | Best target for exporting a Body Symptom Map / Pre-Visit Summary PDF into the chart |
| `Observation` | `create`, `read`, `search-type`, `update` | Patient-facing writes land in *Patient-Entered Flowsheets* and require a provider flowsheet order in Epic first |
| `Patient` | `create`, `read`, `search-type` | Also supports `$match` and `$summary` |
| `Procedure` | `create`, `read`, `search-type`, `update` | — |
| `QuestionnaireResponse` | `create`, `read`, `search-type` | Strong option for structured pre-visit/PROM/symptom submissions |
| `ServiceRequest` | `create`, `read`, `search-type`, `update` | — |
| `Task` | `read`, `search-type`, `update` | Supports `code=community-resource` and `code=episode-checklist` |

*(Note: Even when a write interaction appears in the CapabilityStatement, Jefferson IT must still explicitly enable the corresponding Epic endpoint/scope for your registered Client ID.)*

### Key Search-Parameter Constraints & Notable Read-Only Resources

- **`Appointment` (`read`, `search-type` only — no `create`/`update`/`$book`):**
  - Supports `service-category=surgery` (scheduled surgeries) vs. `service-category=appointment` (all other visits) — very useful for Phase 2 Pre-Op detection.
  - Standard Epic `Appointment.Search` requires a `patient` parameter, so you cannot freely query all clinic visits for a surgeon by `practitioner`/`date` alone via standard patient-scoped FHIR.
- **`CarePlan`:** `category` is explicitly documented as a **required** search parameter.
- **`Observation`:** Requires Epic categories (`laboratory`, `vital-signs`, `social-history`, `survey`, `sdoh`, `imaging`, etc.) or specific LOINC/SNOMED/flowsheet/SmartData codes.
- **`List`:** Supports `code=patients` with an organization-specific `identifier` OID (`system|id`) to retrieve pre-built Epic Patient Lists (requires provider/user context).
- **Other relevant read-only resources:** `CareTeam`, `Encounter`, `EpisodeOfCare`, `Flag`, `Goal`, `ImagingStudy`, `Location`, `Media`, `MedicationRequest` (categories: `inpatient`, `outpatient`, `community`, `discharge`), `Practitioner`, `PractitionerRole`, `Questionnaire`.

---

## 3. MyChart Integration Patterns & Real-World Precedents

### How Custom Web Apps Integrate with Epic MyChart & Hyperspace

1. **MyChart Menu Link + OIDC/SMART SSO (Recommended Production Patient Path):**
   - Jefferson's Epic team adds a custom menu link or deep link inside **MyJeffersonHealth**.
   - Using **OpenID Connect (OIDC) / SMART on FHIR SSO** (enabled on Jefferson's server via `sso-openid-connect`), patients transition seamlessly without a second login.
   - **Mobile vs. Web container nuance:** Inside the **MyChart mobile app**, third-party links typically open in an **in-app WebView** (or secure browser sheet). On **MyChart desktop web**, plan for a **full-page SSO redirect or new tab** rather than an embedded third-party `<iframe>`, because MyChart Web enforces strict `X-Frame-Options` / CSP `frame-ancestors` headers and modern browsers block cross-origin OAuth cookies/storage inside iframes.
2. **Standalone SMART on FHIR Launch ("Sign in with MyJeffersonHealth"):**
   - Patients open your web app directly and authenticate with MyJeffersonHealth credentials via OAuth 2.0 + PKCE (`S256`).
   - Easiest way to pilot before asking Jefferson IT to modify MyChart menus.
3. **Clinician Side (Epic Hyperspace / Hyperdrive):**
   - Epic natively supports **embedded iframes/webviews inside Hyperspace/Hyperdrive** via SMART on FHIR EHR Launch (`launch-ehr`, `context-ehr-patient`, `context-ehr-encounter`).
   - Because the Surgeon and Nurse Navigator views are **multi-patient clinic dashboards**, they can either run as a standalone internal web app (with Entra ID SSO + Epic Backend Services) or open from an Epic activity/toolbar tab.

### Real-World Precedents (Orthopedic, Spine & Surgical Pathways)

- **SeamlessMD** (Epic Showroom & Toolbox partner) — surgical & orthopedic/spine care pathways integrating MyChart SSO/SMART on FHIR, embedded Hyperspace clinician dashboards, flowsheet/SmartData write-backs, and In Basket alerts at **University of Rochester Medicine**, **MultiCare Health System**, **Atrium Health**, **UAB Health System**, **William Osler Health System**, and **Advocate Health**.
- **Force Therapeutics**, **Twistle (Health Catalyst)**, and **GetWell** — orthopedic/spine episode-of-care platforms combining MyChart patient pathways, PROMs/symptom tracking, and Epic bi-directional integrations.
- **Health Systems Building Natively Inside MyChart:**
  - **Novant Health** & **University of Iowa Health Care** — structured surgical/joint-replacement and chronic care plans inside **MyChart Care Companion**.
  - **Mass General Brigham** & **NYU Langone Health** — embedded MyChart virtual care / Home Hospital symptom tracking and triage workflows.
  - **Johns Hopkins Medicine** — **MyChart Bedside** WebView experiences for inpatient/post-op milestones and care team schedules.

> **Positioning against MyChart Care Companion:** Expect Jefferson IT to ask *"Could we build this in MyChart Care Companion?"* Care Companion handles basic To-Do lists and surveys, **but cannot deliver** an interactive canvas Body Symptom Mapper, PT relief percentage tracking, or a multi-patient Surgeon Pre-Visit Imaging Hold / Nurse Navigator PACS-chasing command center. Framing the proposal around those gaps makes the business case much clearer.

---

## 4. Screen-by-Screen Feasibility Matrix (All 11 Stitch Screens)

| # | Screen | Saved File | Clean Epic FHIR R4 Reads | Gaps, Caveats & Recommended Design |
|---|---|---|---|---|
| 1 | **Patient Recovery** | [PatientView.html](screens/patient-recovery/PatientView.html) | `Patient`, `Procedure`, `MedicationRequest`, `Appointment`, `Observation` (pain VAS trend) | **Write-back caveat:** Patient-facing `Observation.Create` writes to *Patient-Entered Flowsheets* only after a provider places a flowsheet order in Epic. Keep recovery %, 6-week milestones, daily BLT checklist, and walking minutes in your app DB; optionally sync pain scores via `Observation`/`QuestionnaireResponse`. |
| 2 | **Surgeon View** | [SurgeonView.html](screens/surgeon-command/SurgeonView.html) | Per-patient milestones: `Appointment`, `ServiceRequest` (ordered MRI/X-ray), `DiagnosticReport`/`ImagingStudy`, `Procedure`, `Observation` | **Two Epic constraints:** (1) Multi-patient roster: `Appointment.Search` normally requires `patient` — solve via **Backend Services (`private_key_jwt`)** + Epic **Patient List** (`List?code=patients&identifier=<OID>`) or an HL7 SIU feed / proprietary `GetProviderAppointments` API. (2) "Send MyChart Imaging Reminder": `Communication.Create` is *Community Resource (SDOH)*, not MyChart messaging; requires Epic Interconnect messaging APIs, navigator queue routing, or compliant SMS. |
| 3 | **Outpatient Spine** | [OutpatientSpineView.html](screens/patient-outpatient/OutpatientSpineView.html) | `Appointment` (surgeon/PT/pain visits), `Location` (clinic address), `Procedure` (ESI) | Deep-link "MyChart PreCheck-In" to MyChart. Store quick PT check-in (*Still Helping / Wearing Off / No Relief*) and 70%/30% symptom summary in app DB (optionally export via `DocumentReference` / `QuestionnaireResponse`). |
| 4 | **Pre-Op Prep** | [PreOpView.html](screens/patient-preop/PreOpView.html) | `Appointment?service-category=surgery` (date & OR location), PAT/consent `Appointment`, `MedicationRequest` | **Clinical safety critical:** Epic FHIR does not expose discrete fields for anticoagulant holds (*Eliquis 3 days / Aspirin 7 days / NPO 11:59 PM*) — those typically live in PAT notes/SmartPhrases. Never auto-compute holds solely from `MedicationRequest`; require a **clinician/PAT-verified hold plan** entered in the app or sourced from structured SmartData Elements. |
| 5 | **Post-Op 1-Year** | [PostOpView.html](screens/patient-postop/PostOpView.html) | `Procedure`/`Appointment` (post-op day), `Appointment`/`ServiceRequest` (suture check, 6-wk X-ray), `Observation` | Drive the `D12 → 6 Wk → 3 Mo → 6 Mo → 1 Yr` roadmap and BLT/driving guidelines from procedure-keyed templates in your app DB (mapped to surgical CPT/SNOMED codes). |
| 6 | **Nurse Navigator Triage** | [NavigatorTriageView.html](screens/navigator-triage/NavigatorTriageView.html) | Missing-imaging detection (`ServiceRequest` active without resulted `DiagnosticReport`/`ImagingStudy`), PAT readiness (`DocumentReference`, `Encounter`, `Task`) | **Three non-FHIR gaps:** (1) "Reschedule Visit": `Appointment` is read/search-only — requires Epic Cadence/proprietary scheduling APIs or launching into Hyperspace. (2) Outside PACS pulls (Main Line Health, Penn PowerShare): track status in app DB until imaging appears in Epic. (3) Red-flag escalations (e.g., POD 2 fever `101.4°F`): add an immediate *"Call Spine Desk / Go to ED"* banner and route urgent alerts to **Epic In Basket** so they never sit unmonitored in a standalone inbox. |
| 7 | **Day-of-Surgery & Discharge** | [DayOfSurgeryView.html](screens/patient-day-of-surgery/DayOfSurgeryView.html) | `MedicationRequest?category=discharge`, `Procedure`, `Encounter` | Live OR status (`Check-In → Pre-Op → In OR-3 → PACU`) and spouse SMS aren't reliably driven by FHIR polling (Epic has native MyChart Surgery Tracker powered by OpTime). PACU nursing flowsheets may not release to patient FHIR in real time. Defer live OR tracking to native MyChart or an OpTime HL7 feed; keep the discharge checklist and red-flag card in your app. |
| 8 | **Outpatient Unscheduled** | [OutpatientUnscheduledView.html](screens/patient-outpatient-unscheduled/OutpatientUnscheduledView.html) | **Clean FHIR match:** active `ServiceRequest` referrals (surgeon/PT/pain) without a matching future `Appointment` automatically flag the unscheduled state | Click-to-call buttons (`1-800-JEFF-NOW`, Moss-Magee PT, Pain Clinic) work via `tel:` links. Save pre-visit symptom chips to app DB + optional `QuestionnaireResponse`. |
| 9 | **Physical Therapy Log** | [PhysicalTherapyView.html](screens/patient-outpatient-pt/PhysicalTherapyView.html) | `Appointment` / `Encounter` (especially clean for Moss-Magee PT on Jefferson's Epic instance) | Retain manual `+ Log Visit` for outside PT clinics. Relief % (`+40% better`) and *Improved / No Change / Worse* tags aren't native `Appointment` fields — store in app DB and optionally summarize via `QuestionnaireResponse` or `DocumentReference`. |
| 10 | **Pain Management & Meds** | [PainManagementView.html](screens/patient-outpatient-pain/PainManagementView.html) | `Appointment` (Pain Center), `Procedure` (TFESI / Medial Branch Block), `MedicationRequest` | Procedure relief % / duration (*Still Active / Wore Off*) and patient-rated medication efficacy aren't writable on Epic `Procedure` or `MedicationRequest` — store in app DB and surface to the surgeon. |
| 11 | **Body Symptom Mapper** | [SymptomMapperView.html](screens/patient-outpatient-symptoms/SymptomMapperView.html) | `DocumentReference.Create` (chart filing), `BodyStructure.Create` (less suited to freehand maps) | Store canvas strokes, region percentages (`70% Back / 30% Left Leg`), and aggravating/relieving factors as **JSON in PostgreSQL/SQL Server**, and export a **PNG/PDF clinical summary** filed into Epic via **`DocumentReference.Create`** (plus live rendering in the Surgeon View). |

---

## 5. Tech Stack Evaluation & Jefferson Health Job Listing Insights

### Java + Spring Boot + HAPI FHIR Architecture Notes

- **Why it fits:**
  - **HAPI FHIR** (`hapi-fhir-client` + `hapi-fhir-structures-r4`) is the standard Java FHIR library (Apache 2.0, full R4 models, fluent client API, `BearerTokenAuthInterceptor`).
  - **Spring Boot as a Backend-for-Frontend (BFF)** is preferred by hospital InfoSec teams because OAuth2 tokens, `private_key_jwt` keys, and FHIR calls remain server-side rather than in browser `localStorage`.
  - **UI reuse:** The Stitch screens are Tailwind + vanilla JS and can be served directly via **Thymeleaf + HTMX/Alpine.js** for a rapid prototype, or ported into **React + TypeScript** / **Angular** while reusing [tailwind.config.js](tailwind.config.js) design tokens.
- **Implementation guardrails:**
  - Use HAPI FHIR as a **client** (not a JPA FHIR server); use Spring Data JPA for app-owned tables (body maps, PT relief, triage queues, milestone templates).
  - Register `FhirContext.forR4()` as a **singleton Spring `@Bean`** (expensive to create) and construct lightweight per-request `IGenericClient` instances bound to the user's bearer token.
  - **Separate Patient vs. Clinician authentication completely:** The demo header switcher between *Patient View* and *Surgeon View* in the Stitch mockups must become **separate OAuth/SMART client registrations and strict RBAC-isolated routes** in production.

### Insights from Jefferson Health Software & IT Job Listings

Public postings across Jefferson's Workday portal and job boards (e.g., *Expert Software Engineer – AI Development*, *AI DevOps*, *Full Stack / Application Developer*, *Senior Software Engineer – ServiceNow*, *Epic Integration Analyst*, *BI Developer*) reveal:

- **Cloud & Infrastructure (strongest signal):** **Microsoft Azure** is Jefferson's core cloud (they migrated core Epic EHR workloads to Azure and run their Azure-hosted **"AI Factory"**), alongside **Azure App Services**, **Azure DevOps**, **Docker / Kubernetes**, and **Terraform / Bicep**. *(AWS/GCP also appear as general familiarity.)*
- **Backend Languages & Frameworks:** Postings explicitly span **Java (Spring / Spring-MVC)**, **C# / .NET**, **Python**, and **Node.js / JavaScript / TypeScript** (REST/gRPC APIs), plus **SQL Server** and relational/NoSQL databases.
- **Frontend Frameworks:** **React** and **Angular** with **TypeScript / JavaScript**, HTML, and CSS.
- **EHR & Enterprise Integration Stack:** **Epic Bridges**, **Cloverleaf** (HL7 v2 interface engine), **FHIR / HL7 / XML / JSON**, **MuleSoft**, **ServiceNow** (ITSM/HRSD), **Salesforce**, **Workday**, and **Microsoft Power Platform / Copilot Studio**.

### Stack Alignment Takeaways

- **Java + Spring Boot + HAPI FHIR** fits directly inside Jefferson's listed backend stack (Java/Spring is explicitly cited).
- **Strongest Microsoft-native alternative:** **C# / ASP.NET Core + Firely .NET SDK (`Hl7.Fhir.R4`)** if the receiving internal team is primarily .NET/Azure.
- **Frontend choice:** **React + TypeScript** (or **Angular**) aligns best with Jefferson's web teams long-term; **Thymeleaf** is fine for a fast prototype/demo.
- **Deployment pitch:** Containerize with **Docker**, target **Microsoft Azure** (with Microsoft Entra ID SSO for surgeons/navigators), and note awareness of **Epic Bridges / Cloverleaf** for future HL7 feeds.

*(Note: Public job postings span multiple Jefferson IT/AI teams rather than prescribing one mandatory UI framework, so confirm ownership and standards with your local IS&T contact before locking in long-term production tooling.)*

---

## 6. HL7 v2 vs. HL7 FHIR (and Epic Bridges / Cloverleaf)

**HL7** (*Health Level Seven International*) publishes both the modern **HL7 FHIR** REST API standard and the classic **HL7 v2** hospital messaging standard. The key distinction is **Pull vs. Push**:

| | **HL7 FHIR (Modern)** | **HL7 v2 (Classic Hospital Backbone)** |
|---|---|---|
| **Style** | REST API (JSON/XML over HTTPS) | Event-driven pipe-delimited (`\|`) text messages (typically MLLP/TCP) |
| **Direction** | On-demand **pull** (*"Get Elena Vance's meds right now"*) | Real-time **push** (*"Elena's surgery was just booked"*) |
| **Best for** | Loading/displaying a specific patient's chart | Keeping clinic schedules, surgery boards, and triage queues synced automatically |

### HL7 v2 Message Types Relevant to This Dashboard

- **`SIU`** *(Scheduling Information Unsolicited)* — appointments/surgeries booked, rescheduled, or canceled.
- **`ORM` / `ORU`** *(Orders / Results)* — imaging or PT orders placed (`ORM`) and radiology/lab reports resulted (`ORU`).
- **`ADT`** *(Admit, Discharge, Transfer)* — check-in, pre-op, OR/PACU transfers, and discharge.

Sample scheduling event (`SIU^S12`):

```text
MSH|^~\&|EPIC|JEFFERSON|SPINE_DASH|JEFFERSON|202612210900||SIU^S12|MSG001|P|2.5.1
SCH|12345||||||OUTPT_SPINE|30|MIN|^^^20261222090000^20261222093000|||||THORNE^MARCUS^MD
PID|1||MRN987654||VANCE^ELENA||19720415|F
```

### How Jefferson's `Epic Bridges` + `Cloverleaf` Fit In

1. **Epic Bridges** sends and receives HL7 v2 interfaces out of Epic.
2. **Cloverleaf** acts as the enterprise message router/translator — filtering Epic's stream (e.g., *"only Spine Surgery SIU scheduling events"*) and forwarding them to your app, either as raw HL7 v2 (parseable in Java via **HAPI HL7v2**) or transformed into JSON webhooks posted to a Spring Boot REST endpoint.

- **Phase 1 (MVP):** Skip HL7 v2 and stick to **FHIR R4** (+ an Epic Patient List if needed) to avoid interface-engine build lead time.
- **Phase 2 (Real-Time Command Center):** Add an **HL7 v2 `SIU` + `ORU` feed via Cloverleaf** so the Surgeon and Navigator views stay automatically updated as visits change and imaging results arrive.

---

## 7. Phased Proposal Roadmap for Jefferson Health

Because this is an **internal Jefferson Health proposal**, you do **not** need a commercial Epic Showroom (formerly App Orchard) listing. Jefferson's Epic analysts can provision it as a **self-developed / organization local SMART on FHIR app**, and you can prototype immediately against Epic's public R4 sandbox (`https://fhir.epic.com`).

### Phase 1 — High-Impact, Low-Friction MVP (Read-Only FHIR + Local DB)
- Request **read-only** Epic FHIR R4 scopes (much faster for Jefferson IS&T and Clinical Informatics to approve).
- **Patient Spine Companion** (SMART Standalone / MyChart login): upcoming visits, unscheduled referral alerts, PT & Pain logs, and Body Symptom Mapper stored in Postgres/SQL Server.
- **Surgeon & Navigator Pre-Visit Imaging Readiness Dashboard:** flags upcoming clinic patients missing ordered MRI/X-ray studies (backed by an Epic Patient List via Backend Services). Delivers immediate, measurable ROI by preventing wasted clinic visits.

### Phase 2 — Deep Epic & MyChart Integration
- Add a **MyJeffersonHealth menu SSO link** (in-app WebView on mobile; SSO redirect/tab on desktop web) and an **embedded SMART tab in Hyperspace/Hyperdrive** for surgeons.
- Enable targeted write-backs: `DocumentReference.Create` (Body Symptom Map + Pre-Visit Summary PDF), `QuestionnaireResponse.Create` / patient-entered flowsheets (with required Epic orders).
- Coordinate with Jefferson IT on **Epic Bridges / Cloverleaf** (`SIU` + `ORU` feeds), **Epic In Basket** escalation routing for urgent post-op symptoms, and MyChart messaging / scheduling workflows.

### Hosting, Security & Governance Checklist
- Host inside **Jefferson's existing HIPAA-compliant Microsoft Azure** environment to avoid third-party BAA friction.
- Use **Microsoft Entra ID SSO** for clinician/navigator auth and strict RBAC separation from patient SMART tokens.
- Keep **anticoagulant/NPO holds** clinician-verified and enforce clear **red-flag escalation banners** (plus In Basket integration) for urgent post-op symptoms.
