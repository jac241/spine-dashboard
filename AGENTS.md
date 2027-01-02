# AGENTS.md

This is an application that will serve as an internal demo to stakeholders at Jefferson hospital to propose a web app for improving care for spine patients. It will likely never be actual patient facing, at least not in this current form.

Engineering standards, documentation requirements, null-safety rules, and security guardrails for the **MyJeffersonHealth Spine Surgery Dashboard** (`edu.jefferson.spine`).

## REST endpoint architecture
- Stick to the Ruby on Rails pattern of using HTTP verbs for a resource. Instead of POST appointments/1/cancel do POST cancellations#create

## Database schema
- Propose, justify, and explain to the user any changes that will be made to the database schema. Require verification before implementing schema changes.
- **Never edit an already-applied Flyway migration**: Once a `V*__*.sql` migration exists and may have been applied locally or in another environment, always add a new forward migration (`V(N+1)__*.sql`) rather than modifying the existing file (to avoid Flyway checksum mismatches).

## Persistence, Transactions & Auditing

- **Short DB-only transactions (never hold DB connections across FHIR HTTP)**: Never place `@Transactional` on service methods that perform outbound Epic FHIR reads. Wrap only the PostgreSQL read/write and mutation audit in a short `TransactionTemplate` block so the transaction commits and releases its connection before any FHIR refresh runs.
- **Prevent deleted-row resurrection on UUID entities**: For updates and deletes of entities with application-assigned `UUID` IDs, load the row inside the write transaction via an ownership-scoped `@Lock(LockModeType.PESSIMISTIC_WRITE)` query (e.g., `findLockedByIdAndPatientId`) rather than saving a previously detached entity.
- **Atomic mutation audits vs. standalone security audits**: Record create/update/delete/rating audits inside the same write transaction via `AuditService.recordInCurrentTransaction(AuditEventType, AuditActor, ...)` (`Propagation.REQUIRED`) using `AuditActor.fromPrincipal(principal, remoteIp)`. Reserve `AuditService.record(...)` (`REQUIRES_NEW`) for standalone security/auth events that must persist even if the surrounding operation fails.

## Project Scope & Preserved Assets

- Hybrid architecture combining **Epic FHIR R4** reads (via HAPI FHIR client) with **local PostgreSQL** persistence for app-owned clinical workflows, identity linking, and append-only auditing.
- Base Java package: `edu.jefferson.spine`.
- **Keep untouched**: `tailwind.config.js`, `DESIGN.md`, `FEASIBILITY_AND_ARCHITECTURE.md`, and `screens/**`. Wrap `tailwind.config.js` from `tailwind.app.config.js` rather than editing it.
- **Clinical & product assumptions**: Record newly introduced clinical/product assumptions, rationale, and open questions for Jefferson surgeons and IT/security teams in `docs/clinical-and-product-assumptions.md`.

## Javadoc Standards (Mandatory)

Every public service, FHIR gateway, entity, repository method with non-trivial contracts, DTO/record, and view model MUST include clean Javadoc that passes `maven-javadoc-plugin` doclint with zero errors and covers these three areas:

1. **Data Provenance** — Explicitly identify the source of truth for data returned, accepted, or stored:
   - Live from **Epic FHIR R4 API** (name the resource and search/read interaction, e.g., `GET /Patient/{id}`).
   - Stored **locally in PostgreSQL** (name the table/column ownership).
   - **Cached/refreshed locally** from Epic (e.g., `patients.display_name` stored locally and refreshed whenever the FHIR `Patient` resource is fetched).
2. **Thrown Exceptions (`@throws`)** — Document every checked and meaningful runtime exception along with the exact condition that triggers it (for example: `FhirUnauthorizedException` on upstream Epic HTTP `401`, `OAuth2AuthenticationException` on missing top-level `"patient"` claim, or domain/constraint failures).
3. **Method Preconditions** — Explicitly document preconditions that cannot be enforced cleanly by Java's type system (for example: required authenticated role or session principal, required Spring profile, transaction propagation expectations such as `REQUIRES_NEW`, or numeric/format invariants such as non-empty MRN pairs).

Simple, self-describing members that add no provenance, precondition, or `@throws` detail beyond their enclosing type may omit Javadoc: builder `builder()`/setters/`build()`, standard Spring DI constructors, pure defensive-copy record compact constructors (`List.copyOf(...)`), simple factories/converters/getters/predicates (e.g., `defaults()`, `empty()`, `toRules()`), bare `{@inheritDoc}` overrides, and thin forwarding delegates. Doclint runs with `-Xdoclint:all,-missing` so written Javadoc remains strictly validated without requiring boilerplate comments.

## Null-Safety (JSpecify + NullAway)

- Every package under `edu.jefferson.spine` MUST contain a `package-info.java` annotated with `@org.jspecify.annotations.NullMarked` (JSpecify `@NullMarked` does **not** cascade to subpackages).
- Use `org.jspecify.annotations.Nullable` **exclusively**. Never introduce `javax.annotation.Nullable`, `jakarta.annotation.Nullable`, or JetBrains `@Nullable`.
- Prefer `Optional<T>` for normal absence on repository and service lookups. Use `@Nullable` where framework, JPA entity, or JTE template contracts require nullable values.
- All production and test Java code MUST compile cleanly under **Error Prone + NullAway** (`JSpecifyMode=true`, `AnnotatedPackages=edu.jefferson.spine`, `HandleTestAssertionLibraries=true`).
- **Inline null checks for NullAway**: NullAway does not narrow nullability through custom helper methods like `isBlank(@Nullable String)`. Check `value != null && !value.isBlank()` inline on local variables instead.

## Naming, Code Structure & Reuse

- **Avoid ambiguous clinical abbreviations in code and schema**: Spell out domain terms consistently across Java packages, classes, enums, and PostgreSQL tables/constraints/indexes (e.g., `PhysicalTherapy` / `physical_therapy_*` / `PHYSICAL_THERAPY_*`, never `Pt` / `pt_*`, since `Pt` reads as "patient" in healthcare). Short abbreviations like `PT` are fine in patient-facing UI copy when unambiguous.
- **Prefer explicit, self-describing names**: Name helper methods, internal records, and accessors for the exact entity or query they represent (e.g., `loadClassifiedCompletedAppointmentsWithPractitioners`, `matchedUpcomingAppointments`, `MergedCompletedPhysicalTherapySession`) rather than terse or generic labels (`loadClassifiedCompleted`, `matchedUpcoming`, `MergedCompletedEntry`).
- **Keep visibility minimal without unrequested API churn**: Default new internal helpers and collaborators to `private` or package-private; only make methods `public` when callers outside the package need them, and do not change existing public method signatures/calling patterns unless explicitly asked.
- **Reuse and separate pure logic**: Deduplicate shared service pipelines and validation constants, and extract pure merging/sorting/aggregation logic into focused package-private collaborators (e.g., `*Aggregator`) so services stay focused on orchestration.
- **Reuse shared cross-domain primitives & Unicode-aware text normalization**: Share cross-cutting types instead of duplicating per-domain copies (`AuditActor`, `FhirAppointmentLoader`, `FhirAppointments.stripToNull` / `normalizeClinicKey`, `PainClinicSuggestionBuilder`, `FormValidationSupport`, `HtmxFragmentResponses`). For user-submitted text and matching keys, use `FhirAppointments.stripToNull` / `normalizeClinicKey` (which handle both `Character.isWhitespace` and `Character.isSpaceChar` / `\p{Z}`, including NBSP `U+00A0`) rather than bare `String.strip()` / `String.isBlank()`.
- **Sync `@DefaultValue` with `application.properties`**: When updating `@ConfigurationProperties` defaults, also update any explicit override in `src/main/resources/application.properties`.
- **Identify opportunities for code reuse**: when implementing functionality, particularly at the service layer, search through other classes in the same layer in other packages / use-cases to identify opportunities for code reuse. Surface these to the user.
- **Spring constructor bindings & compatibility**: When adding an overloaded convenience constructor to a `@ConfigurationProperties` Java `record`, annotate the canonical constructor with `@org.springframework.boot.context.properties.bind.ConstructorBinding`. `@Service` beans MUST declare a single Spring DI constructor with non-null persistence, audit, and `TransactionTemplate` collaborators — never add test-only compatibility constructors or `@Nullable TransactionTemplate` fallbacks.

## Formatting, Linting & Architecture Guardrails

- **Spotless (Palantir Java Format)** — 4-space indentation, unused imports removed, trailing whitespace trimmed, newline at EOF. Run `./mvnw spotless:apply` when formatting changes; `spotless:check` runs during `./mvnw verify`.
- **Error Prone + NullAway** — Configured in `maven-compiler-plugin`, scoped to `edu.jefferson.spine` so JTE-generated template classes under `gg.jte.generated.*` are excluded. JDK 27 `--add-exports` flags live in `.mvn/jvm.config`.
- **ArchUnit** — Enforced automatically in the test suite (`ArchitectureRulesTest`):
  - Every package under `edu.jefferson.spine` has `@NullMarked`.
  - Only `org.jspecify.annotations.Nullable` is used for nullability.
  - Controllers in the `/patient/**` namespace never accept a client-supplied `patientId` path or query parameter.
  - Controllers never invoke HAPI FHIR `IGenericClient` directly (route through gateway/service classes).
  - Every top-level `*ServiceTest` extends `AbstractWebIntegrationTest`, every `@Service` declares a single constructor, and no `@Service` declares a `@Nullable` `TransactionTemplate` field.
- **Javadoc (`maven-javadoc-plugin`)** — Doclint runs cleanly with zero errors.

## Healthcare Security, Privacy & Clinical Safety

- **No PHI, tokens, or secrets in logs/audits/errors**: Never serialize `OAuth2User`, `OidcIdToken`, access/refresh tokens, client secrets, or raw clinical payloads into logs, `/login?error=...` redirects, or `audit_events.details`. Use an explicit allowlist of IDs and codes.
- **Patient identity isolation**: Resolve the active patient strictly from the server-side `SpineUserPrincipal` (keyed on the OAuth2 token response's top-level `"patient"` claim, never `id_token.sub`, to preserve MyChart proxy safety). Record `actor_subject`/`actor_fhir_user` separately from `patient_id` in `audit_events`.
- **Clinical safety**: Never auto-compute anticoagulant/medication holds solely from FHIR `MedicationRequest` records; Pre-Op holds require a clinician-verified plan.
- **Orthogonal runtime & demo mode**: Keep runtime environment profiles (`prod` default vs. `dev` for JTE precompilation, asset fingerprinting, `Secure` cookies, session timeout, Docker Compose, and logging) orthogonal to `spine.demo.enabled` (`SPINE_DEMO_ENABLED`, defaulting to `true` in both `dev` and `prod` for side-by-side demo personas + per-session mock FHIR routing, with `SPINE_DEMO_ENABLED=false` opt-out for strict Epic-only deployments).
- **CSP & HTMX**: Maintain `Content-Security-Policy: default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'` and `X-Frame-Options: DENY`. Keep JavaScript in external `/js/*.js` files (no inline `<script>` or `onclick="..."` handlers in `.jte` templates).

## Epic FHIR R4 Client & Mapping Conventions

- **Trusted FHIR server boundary**: Treat the configured upstream FHIR server (Epic Interconnect R4 over HTTPS or loopback demo HAPI FHIR R4) as trusted. Do **not** add adversarial-server defenses against it (such as custom off-origin `next`-link URL rewriters, disabling HTTP redirects, or re-verifying server-side `?patient={id}` isolation on every returned resource). Enforce patient isolation at the app boundary (`SpineUserPrincipal` → server-side query parameters).
- **Bundle pagination invariants**: Paginate FHIR `Bundle` searches using HAPI's built-in `client.loadPage().next(current).execute()` with a bounded page cap (e.g., 20 pages), a `next`-link cycle guard, `match`-only entry filtering (`search.mode` absent or `MATCH`, skipping `include`/`outcome`), resource-ID deduplication, and fail-closed `FhirDataUnavailableException` on `null` page responses (e.g., HTTP `204`) or blank `next.url`.
- **Extension-only primitive null-safety**: In HAPI FHIR R4, `hasStatus()` (and similar `has*()` helpers) can return `true` for extension-only primitives (e.g., `_status` with `data-absent-reason`) even when `getStatus()` returns `null`. Always null-check the getter value rather than relying on `has*()`.
- **Date & partial-date fidelity**: FHIR `DateTimeType` / `Period` values may carry `YEAR`, `MONTH`, or `DAY` precision. Never call `getValue()` blindly on `YEAR`/`MONTH` precision (which fabricates a calendar day); omit or handle partial precision explicitly. Anchor date-only (`DAY`) values at noon in `outpatientProperties.clinicTimezone()` (not UTC) to prevent day-shift across timezones.
- **`CodeableConcept` display vs. classification**: Keep classification label extraction (`text` + coding displays/codes) separate from patient-facing display extraction (one preferred human-readable label per concept: `text`, else first non-blank `coding.display`, never raw numeric SNOMED/CPT/ICD codes).
- **Reference enrichment & Care Everywhere safety**: Only enrich relative or same-server-base `Practitioner`/`Location` references via follow-up FHIR reads; skip external references (e.g., Care Everywhere) while keeping inline `display` text. When scanning multi-actor lists (e.g., `performer`), keep the first usable actor's reference and display paired together.
- **Gateway `@throws` Javadoc**: Document all propagated HAPI exceptions on FHIR gateway contracts (`BaseServerResponseException`, `FhirClientConnectionException` including malformed JSON on HTTP 200, `NonFhirResponseException`, and `FhirDataUnavailableException`).

## Frontend & HTMX UX Conventions

- **In-flight feedback on all server actions**: Every button that triggers a server request (HTMX or standard form `POST`) MUST disable itself while in flight (`hx-disabled-elt` or `.is-submitting`) and include `@template.components.buttonSpinner()`.
- **Form & inline edit controls**: Pair save actions with a neutral (non-primary) `Cancel` button and use concise labels (e.g., `Save` rather than repeating the section name). Restore inline edit `Cancel` via a DB-only `GET .../{id}` (`#show`) endpoint rather than reloading the full section/FHIR, and badge patient-entered records `"Entered by you"`.
- **Save confirmation toasts**: Successful HTMX create/update/delete/rating mutations SHOULD emit a localized, non-PHI out-of-band toast via `@template.components.toastOob(...)` targeting `#toast-region` — including when the PostgreSQL write commits but a post-commit FHIR refresh fails and renders a degraded/warning fragment.
- **Paired combobox autofill & keyboard access**: When selecting a clinic/location suggestion auto-populates a paired specialist/therapist input, track auto-filled values with `dataset.autofilledValue` so switching options updates or clears prior auto-filled values without overwriting user-typed input, and support keyboard selection (`click`/Enter/Space) and `focusout` dismissal in addition to pointer `mousedown`.
- **No `data:` URIs in CSS**: Because `Content-Security-Policy` enforces `default-src 'self'` without relaxing `img-src`, never rely on `data:image/svg+xml` URLs (including Tailwind plugin defaults like `@tailwindcss/forms`); override them with self-hosted SVGs under `/css/`.

## TDD & Standard Commands

Follow Red-Green-Refactor (unit tests + WireMock FHIR client tests + `MockMvcTester`/Jsoup request tests against cached Testcontainers PostgreSQL):

- **Service integration test standard**: Every Spring `@Service` test suite (`*ServiceTest`) MUST extend `AbstractWebIntegrationTest` so services run inside the shared cached Spring context with `MutableTestClock`, Testcontainers PostgreSQL (real transactions, JPA auditing, and row locks), and WireMock FHIR R4 stubs (`FhirWireMockStubs`) — never instantiating `@Service` beans with `new` and mocked repositories. Keep stateless domain collaborators (classifiers, aggregators, presenters, formatters, `FhirCallScope`, `FhirAppointmentLoader`) as fast plain-JUnit unit tests.

- Fast test loop: `./mvnw test -Dskip.frontend=true`
- Format code: `./mvnw spotless:apply`
- Full verification (frontend build, JTE precompile, Error Prone + NullAway, Spotless check, ArchUnit, tests, Javadoc doclint): `./mvnw verify`
