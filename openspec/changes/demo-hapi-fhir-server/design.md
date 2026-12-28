# Design

## Context

Following `demo-mode-side-by-side-auth`, the server runs live Epic SMART on FHIR R4 OAuth2 and Demo Mode personas concurrently on the same instance. However, `MockFhirPatientGateway` and `MockFhirOutpatientGateway` still duplicate the gateway layer in memory, forcing `PatientIdentityService` and `OutpatientCareService` to inject concrete `EpicFhir*Gateway` + `ObjectProvider<MockFhir*Gateway>` with `switch` routing and multiple constructors. Demo clicks also bypass HAPI's real search query builder, JSON parser, `BundleUtil` unpacking, and `SpineVisitClassifier` exclusion filtering.

Switching Demo Mode to a real loopback-only **HAPI FHIR R4 JPA** sidecar container (`hapiproject/hapi`) seeded with spine + non-spine clinical charts across all 10 Phase 1 read-only FHIR resource types collapses both gateways to single HAPI implementations, validates real FHIR search behavior continuously, and lays the groundwork for Pre-Op/Post-Op views without slowing down `./mvnw verify` or blocking app startup.

## Goals / Non-Goals

**Goals:**
- Run a Distroless `hapiproject/hapi` FHIR R4 sidecar (embedded ephemeral H2, `client_id_strategy=ANY`) strictly on loopback (`127.0.0.1:8088:8080`) with `org.springframework.boot.ignore=true` so Spring Boot starts immediately without waiting on HAPI.
- Eliminate `MockFhirPatientGateway`, `MockFhirOutpatientGateway`, and constructor `switch`/`ObjectProvider` logic from `PatientIdentityService` and `OutpatientCareService` via `FhirCallContext` + `FhirClientFactory` + single `HapiFhirPatientGateway` / `HapiFhirOutpatientGateway` beans.
- Guarantee `FhirClientFactory` never attaches an `Authorization: Bearer` header for `FhirDataSource.DEMO` and throws `IllegalStateException` if `DEMO` is requested when `spine.demo.enabled=false`.
- Seed idempotently with `DemoFhirSeedBundleBuilder` (`BundleType.TRANSACTION`, `PUT` by ID, `Clock`-relative dates) across all 10 Phase 1 read-only FHIR resource types with realistic spine + non-spine/excluded noise for 3 patient personas (`Elena Vance`, `Jordan Ellis`, and new `Robert Chen`).
- Keep seeding simple and lazy (`DemoFhirSeeder.ensureSeeded()`, zero background polling threads) with calm waiting/retry messages when HAPI is starting or down.
- Keep default `./mvnw verify` fast using dual-path WireMock (`/epic/FHIR/R4` vs. `/demo/FHIR/R4`, `spine.demo.auto-seed=false`) plus an opt-in real HAPI Testcontainers test (`@Tag("hapi-container")` / `-Phapi-it`).

**Non-Goals:**
- Starting or polling a real `hapiproject/hapi` Testcontainers container during default `./mvnw verify`.
- Introducing background threads or `@Scheduled` retry loops for seeding.
- Sharing `spine_dashboard`'s PostgreSQL database with HAPI's JPA tables.
- Auto-computing clinical medication/anticoagulant holds from seeded `MedicationRequest` resources.
- Modifying `openspec/changes/demo-mode-side-by-side-auth/**`, preserved design assets, `layout/main.jte`, or existing Flyway migrations (`V1`, `V2`).

## Architecture & Key Decisions

```text
                       GET /login (login.jte)
                        /                  \
       [Always registered]                [spine.demo.enabled=true]
               |                                      |
  Epic SMART OAuth2 + PKCE              GET /demo/login (5 personas)
               |                          -> DemoFhirSeeder.ensureSeeded()
               |                             (if !ready: calm waiting notice)
               |                          POST /demo/session (CSRF)
               |                          -> DemoFhirSeeder.ensureSeeded()
               |                             (if down: ?error=demo_fhir_unavailable)
               +------------------+-------------------+
                                  |
             PatientIdentityService / OutpatientCareService
                  (single gateway, single constructor,
                      zero switch / ObjectProvider)
                                  |
           HapiFhirPatientGateway / HapiFhirOutpatientGateway
                   (accepts immutable FhirCallContext)
                                  |
                        FhirClientFactory
                        /               \
     FhirCallContext.epic(token)    FhirCallContext.demo()
     -> spine.fhir.base-url         -> spine.demo.fhir-base-url
     -> BearerTokenAuthInterceptor  -> NO Authorization header
     -> Live Epic FHIR R4 API       -> 127.0.0.1:8088/fhir (HAPI JPA + H2)
```

### Decision 1: Distroless `hapiproject/hapi` Sidecar in `compose.yaml`
- Add service `hapi-fhir` to `compose.yaml`:
  - Image: pinned `hapiproject/hapi` R4 release tag (e.g., `hapiproject/hapi:v8.2.0` — verify the latest stable `v8.x` tag exists on Docker Hub during apply).
  - Storage: default embedded ephemeral H2 (completely isolated from `spine_dashboard`'s PostgreSQL/Flyway schema; cleanly resets on container restart).
  - Environment:
    - `hapi.fhir.fhir_version=R4`
    - `hapi.fhir.client_id_strategy=ANY` (allows deterministic `PUT /fhir/Patient/mock-elena-vance`)
    - `hapi.fhir.tester.home.server_address=http://localhost:8088/fhir`
  - Port binding: **`127.0.0.1:8088:8080`** strictly (never `0.0.0.0`; document private-network-only placement for hosted prod demos).
  - Label: **`org.springframework.boot.ignore=true`** so Spring Boot Docker Compose support binds `ServiceConnection` only to `postgres` and starts the app immediately without waiting on HAPI.
- Extend `DemoProperties` (`spine.demo.*`):
  ```java
  @ConfigurationProperties(prefix = "spine.demo")
  public record DemoProperties(
          @DefaultValue("true") boolean enabled,
          @DefaultValue("http://127.0.0.1:8088/fhir") String fhirBaseUrl,
          @DefaultValue("true") boolean autoSeed,
          @DefaultValue("2s") Duration seedConnectTimeout) {}
  ```

### Decision 2: `FhirCallContext`, `FhirClientFactory` & Single HAPI Gateways
- Add `public record FhirCallContext(FhirDataSource dataSource, @Nullable String bearerToken)` in `edu.jefferson.spine.fhir`:
  - `FhirCallContext.epic(String bearerToken)`: throws `IllegalArgumentException` if `bearerToken` is blank.
  - `FhirCallContext.demo()`: returns `new FhirCallContext(FhirDataSource.DEMO, null)`.
- Add `@Component public class FhirClientFactory` in `edu.jefferson.spine.fhir`:
  - Uses shared `FhirContext` (plus `FhirProperties` and `DemoProperties`).
  - `public IGenericClient newClient(FhirCallContext context)`:
    - `EPIC`: builds client for `fhirProperties.baseUrl()` and registers `new BearerTokenAuthInterceptor(requireNonBlankToken(context))`.
    - `DEMO`: checks `demoProperties.enabled()` first (throwing `IllegalStateException("Demo FHIR server is disabled when spine.demo.enabled=false")` if `false`), builds client for `demoProperties.fhirBaseUrl()`, and **never** registers any `Authorization` interceptor.
  - Also exposes a lightweight `newDemoSeedClient()` using a short connect/socket timeout (`demoProperties.seedConnectTimeout()` / short read timeout) so `GET /demo/login` stays responsive while HAPI is booting.
- Rename `EpicFhirPatientGateway` → `HapiFhirPatientGateway` and `EpicFhirOutpatientGateway` → `HapiFhirOutpatientGateway`, updating `FhirPatientGateway` and `FhirOutpatientGateway` methods to accept `FhirCallContext` instead of `String bearerToken`.
- Delete `MockFhirPatientGateway` and `MockFhirOutpatientGateway`, extracting shared persona constants (`MOCK_PATIENT_FHIR_ID`, `MOCK_UNSCHEDULED_PATIENT_FHIR_ID`, `MOCK_SURGERY_PATIENT_FHIR_ID`, MRNs, names) into `DemoPersonaFixtures`.
- Simplify `PatientIdentityService` and `OutpatientCareService`: each injects **one** gateway interface bean (`FhirPatientGateway` / `FhirOutpatientGateway`), has **one** constructor, zero `switch`, and zero `ObjectProvider`. `OutpatientCareService.loadOutpatientDashboard(..., FhirCallContext callContext)` passes `callContext` explicitly into `StructuredTaskScope` virtual threads.
- Keep `FhirPatientGateway` / `FhirOutpatientGateway` as the anti-corruption boundary (do **not** expose HAPI `IGenericClient` to services or controllers; preserves ArchUnit rules, NullAway cleanliness, and `OperationOutcome`/`404`/`401` isolation).

### Decision 3: Simple Lazy `DemoFhirSeeder` & Calm Outage UX
- Zero background threads, zero `@Scheduled` loops, zero startup blocking.
- `@Component @ConditionalOnProperty(name = "spine.demo.enabled", havingValue = "true", matchIfMissing = true) public class DemoFhirSeeder`:
  - Holds `AtomicBoolean seeded = new AtomicBoolean(false)`.
  - `public boolean isSeeded()` returns `seeded.get()`.
  - `public synchronized boolean ensureSeeded()`:
    - If `!demoProperties.autoSeed()`, returns `true` (used in WireMock tests where WireMock serves fixtures directly).
    - If `seeded.get()`, returns `true` immediately with zero HTTP calls.
    - Otherwise builds the bundle via `DemoFhirSeedBundleBuilder.build()` and executes `newDemoSeedClient().transaction().withBundle(bundle).execute()`. On success, sets `seeded.set(true)` and returns `true`. On connectivity/timeout/server error, logs a concise non-PHI warning (status/error class only) and returns `false`.
- Touchpoints when HAPI is starting or unreachable:
  1. **`GET /demo/login`:** Calls `demoFhirSeeder.ensureSeeded()`. If `false`, sets model attribute `demoFhirReady = false` so `demoLogin.jte` displays a calm waiting status notice (*"Waiting for the demo FHIR server to start. Patient demos will work once it finishes loading — try refreshing in a moment. Clinician demos and live MyChart sign-in are unaffected."*).
  2. **`POST /demo/session` (patient personas):** Calls `demoFhirSeeder.ensureSeeded()` (returns `redirect:/demo/login?error=demo_fhir_unavailable` if `false`). Also wraps `patientIdentityService.resolveOrProvisionPatient(...)` so any runtime FHIR connection/timeout/server error redirects to `/demo/login?error=demo_fhir_unavailable` with a localized alert banner (never HTTP `500`, never leaking internal URLs or stack traces).
  3. **`GET /patient/spine-visits` (mid-session HAPI outage):** Continues using the existing calm inline **"We could not load your schedule right now / Try Again"** HTMX retry banner (`OutpatientDataUnavailableException`).
  - Note: If HAPI restarts after `seeded` became `true`, a failed `POST /demo/session` patient lookup resets `seeded.set(false)` via `demoFhirSeeder.markUnseeded()` so the next retry automatically re-seeds the fresh ephemeral H2 instance.

### Decision 4: Programmatic Multi-Specialty Seed Bundle (`DemoFhirSeedBundleBuilder`)
- Builds a single atomic FHIR R4 `Bundle` (`BundleType.TRANSACTION`) using HAPI R4 model classes (`org.hl7.fhir.r4.model.*`) and injected `Clock`, with every entry using `HTTPVerb.PUT` and explicit resource ID (`{ResourceType}/{id}`) for idempotent re-seeding and `Clock`-relative upcoming/recent dates in `spine.outpatient.clinic-timezone`.
- **HAPI JPA Search Requirements** (enforced and asserted by `DemoFhirSeedBundleBuilderTest` and `HapiFhirContainerIT`):
  - Every `Appointment` includes `Patient/{id}` in `Appointment.participant.actor` (required for `GET /Appointment?patient={id}`).
  - Every `Appointment.serviceCategory` sets `coding.system = "http://terminology.hl7.org/CodeSystem/service-category"` and `coding.code = "appointment"` or `"surgery"` (HAPI token search matches `coding.code`, not plain `text`).
  - Every `PractitionerRole` sets `practitioner.reference = "Practitioner/{id}"` (required for `?practitioner=`).
  - Every `ServiceRequest` sets `intent = ORDER` and `subject.reference = "Patient/{id}"` (required for `?patient=`).
  - `MedicationRequest`, `DiagnosticReport`, `Observation`, and `Procedure` all set `subject.reference = "Patient/{id}"` so future Pre-Op/Post-Op patient queries work out of the box.

#### Shared Providers & Locations
| Role | `Practitioner` ID & Name | `PractitionerRole` Specialty / Code | `Location` ID & Name |
|---|---|---|---|
| Spine Surgeon | `mock-prac-thorne` — `Dr. Marcus Thorne, MD` (`MD`) | `Orthopedic Spine` / `Attending Spine Surgeon` | `mock-loc-jefferson-spine` — `Jefferson Spine Clinic` (`111 S. 11th St, Suite 400, Philadelphia, PA 19107`, `215-955-7000`); `mock-loc-jefferson-or` — `Jefferson Spine OR` (physical) |
| Spine PA-C | `mock-prac-patel` — `Maya Patel, PA-C` (`PA-C`) | `Orthopedic Spine` / `Spine Physician Assistant` | `mock-loc-jefferson-video` — `Jefferson Video Visit — Spine` (virtual `vi`, no street address, `1-800-533-3669`) |
| Primary Care (noise) | `mock-prac-lee` — `Dr. Hannah Lee, MD` (`MD`) | `Internal Medicine` / `Primary Care Physician` | `mock-loc-pcp` — `Jefferson Primary Care` (physical) |
| Physical Therapy (excluded) | `mock-prac-rivera` — `Alex Rivera, PT, DPT` (`DPT`) | `Physical Therapy` / `Physical Therapist` | `mock-loc-pt` — `Moss-Magee Spine PT` (physical) |
| Pain Management (excluded) | `mock-prac-nair` — `Dr. Priya Nair, MD` (`MD`) | `Pain Management` / `Pain Specialist` | `mock-loc-pain` — `Jefferson Pain Center` (physical) |
| Ophthalmology (noise) | `mock-prac-grant` — `Dr. Samuel Grant, MD` (`MD`) | `Ophthalmology` / `Ophthalmic Surgeon` | `mock-loc-eye-or` — `Wills Eye Surgery Center` (physical) |

#### Patient Charts Across All 10 Phase 1 Read-Only FHIR Categories
1. **`Elena Vance` (`mock-elena-vance` / `MRN987654`) → `Visit Scheduled` (zero "surgery" text):**
   - `Appointment` (`appointment`): 2 matched spine visits (`mock-appt-elena-md` booked in-person `+5d @ 10:30`, `mock-appt-elena-pa` booked telehealth `VIDEO` `+14d @ 14:00`) + 4 filtered-out visits (Primary Care annual physical `+3d`, Moss-Magee Spine PT `+6d`, Jefferson Pain Center injection follow-up `+9d`, `cancelled` spine follow-up `+8d`).
   - `Appointment` (`surgery`): 1 non-spine Cataract Extraction (`mock-surg-elena-eye`, Ophthalmology, `+20d`) proving banner ignores non-spine surgery.
   - `MedicationRequest`: Gabapentin 300mg (spine neuropathic pain), Apixaban/Eliquis 5mg (anticoagulant), Atorvastatin 20mg (unrelated lipid control).
   - `DiagnosticReport`: Lumbar Spine MRI, Chest X-Ray (unrelated), Lipid Panel (unrelated).
   - `Observation`: Lower Back Pain NRS score (`6/10`), HbA1c (unrelated), Blood Pressure (unrelated).
   - `Procedure`: Prior Lumbar Epidural Steroid Injection, Screening Colonoscopy (unrelated).
2. **`Jordan Ellis` (`mock-jordan-ellis` / `MRN654321`) → `Ready to Schedule`:**
   - `Appointment` (`appointment`): 1 non-spine Primary Care clinic visit (`+4d`, filtered out so Stage 3 falls through to referrals).
   - `ServiceRequest`: older active Lumbar Spine Evaluation (`-14d`), newer active Neurosurgery Spine Consultation (`-4d`, selected as newest), even newer active **Moss-Magee Spine PT** referral (`-1d`, excluded by PT rule), and a `completed` spine referral (`-30d`).
   - `MedicationRequest`: Naproxen 500mg, Lisinopril 10mg (unrelated).
   - `DiagnosticReport`: Cervical/Lumbar Spine X-Ray, Complete Blood Count (unrelated).
   - `Observation`: Neck/Arm Pain NRS score (`5/10`), BMI (unrelated).
   - `Procedure`: Prior Physical Therapy Evaluation (non-surgical noise).
3. **`Robert Chen` (`mock-robert-chen` / `MRN445566`) → `Surgery Scheduled`:**
   - `Appointment` (`surgery`): 1 matched Spine Surgery (`mock-surg-robert-spine`, Lumbar Laminectomy & Fusion with `Dr. Marcus Thorne` at `Jefferson Spine OR`, `+18d @ 07:30`) + 1 non-spine Cataract Extraction surgery (`+25d`).
   - `Appointment` (`appointment`): 1 matched Pre-Op Spine Clinic Visit (`Dr. Marcus Thorne`, `+7d @ 09:00`) + 1 excluded Moss-Magee Spine PT session (`+10d`) + 1 non-spine Primary Care clearance visit (`+11d`).
   - `MedicationRequest`: Clopidogrel 75mg (anticoagulant — never auto-computed into holds), Gabapentin 300mg, Metformin 500mg (unrelated).
   - `DiagnosticReport`: Lumbar Spine MRI, Pre-Op CBC/CMP, 12-Lead EKG (unrelated).
   - `Observation`: Vitals (Blood Pressure / Heart Rate), HbA1c, Lower Back Pain NRS score (`7/10`).
   - `Procedure`: Prior Diagnostic Lumbar Discogram, Appendectomy (unrelated).

### Decision 5: Fast Dual-Path WireMock Tests + Opt-In HAPI Container IT
- `AbstractWebIntegrationTest` configures:
  - `spine.fhir.base-url` → `WIRE_MOCK.baseUrl() + "/epic/FHIR/R4"`
  - `spine.demo.fhir-base-url` → `WIRE_MOCK.baseUrl() + "/demo/FHIR/R4"`
  - `spine.demo.auto-seed` → `"false"`
- Unit tests (`FhirCallContextTest`, `FhirClientFactoryTest`, `DemoFhirSeedBundleBuilderTest`, `DemoFhirSeederTest`) validate token invariants, zero `Authorization` header on `DEMO`, disabled-mode rejection, all 10 resource types, HAPI search fields, `Clock`-relative dates, lazy caching, and `markUnseeded()` recovery.
- `HapiFhirContainerIT` (`@Tag("hapi-container")`) boots a real `hapiproject/hapi` Testcontainers container, runs `DemoFhirSeedBundleBuilder` + `DemoFhirSeeder`, executes `HapiFhirPatientGateway` and `HapiFhirOutpatientGateway` + `OutpatientCareService` against it, and asserts live HAPI JPA filtering results for all 3 patient personas (`Elena Vance`, `Jordan Ellis`, `Robert Chen`).
- `pom.xml` excludes group `hapi-container` in default `maven-surefire-plugin` and adds an opt-in `-Phapi-it` profile to run it on demand.

## Risks / Trade-offs

- **[Risk] Cold-start latency or memory footprint of `hapiproject/hapi` (~512MB–1GB RAM, ~15–25s boot)** → *Mitigation:* App starts immediately without waiting; `DemoFhirSeeder` uses a short connect timeout and renders a calm waiting notice on `/demo/login`; default `./mvnw verify` uses WireMock.
- **[Risk] HAPI container restarted while app is running (ephemeral H2 wiped)** → *Mitigation:* On a failed demo patient lookup in `POST /demo/session`, call `demoFhirSeeder.markUnseeded()` and redirect safely so the next click re-seeds automatically.
- **[Risk] HAPI JPA search parameter mismatch (e.g., missing `serviceCategory.coding.code` or `Patient` participant)** → *Mitigation:* Assert structural search invariants directly in `DemoFhirSeedBundleBuilderTest` and verify end-to-end against a real container in `HapiFhirContainerIT`.
- **[Risk] Accidental token leakage to unauthenticated demo HAPI server** → *Mitigation:* `FhirCallContext.demo()` holds `null` bearer token and `FhirClientFactory` never attaches `BearerTokenAuthInterceptor` for `DEMO`, verified by `FhirClientFactoryTest` and `DemoModeEnabledTest`.

## Migration & Rollback

- **Database:** No Flyway schema migration required (`V1` and `V2` remain untouched).
- **Local / Hosted Setup:** Run `docker compose up -d hapi-fhir` (or `docker compose up -d`) alongside `postgres` when using Demo Mode; strict Epic-only deployments set `SPINE_DEMO_ENABLED=false` and run without HAPI.
- **Rollback:** Revert the change to restore `MockFhirPatientGateway` and `MockFhirOutpatientGateway` and remove the `hapi-fhir` service from `compose.yaml`.
