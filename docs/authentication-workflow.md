# Authentication & Security Filter Chain Workflow

This document explains how **MyJeffersonHealth Spine Surgery Dashboard** (`edu.jefferson.spine`) authenticates patients via **Epic SMART on FHIR R4 Standalone Patient Launch** (OAuth 2.0 + OpenID Connect 1.0), how clinician and developer personas operate under orthogonal Spring profiles, and what each rule in the Spring Security filter chains enforces.

For the underlying framework mechanics, see the [Spring Security Servlet OAuth 2.0 Reference](https://docs.spring.io/spring-security/reference/servlet/oauth2/index.html).

---

## 1. End-to-End Epic SMART on FHIR OAuth 2.0 / OIDC Flow

```mermaid
sequenceDiagram
    participant Browser
    participant App as Spring Security (localhost:8085)
    participant EpicAuth as Epic OAuth2 / OIDC
    participant EpicFhir as Epic FHIR R4 API
    participant DB as PostgreSQL

    Browser->>App: 1. GET /oauth2/authorization/epic-patient
    App->>App: SmartAuthorizationRequestResolver adds PKCE (S256), state, nonce, aud
    App-->>Browser: 302 Redirect to Epic /oauth2/authorize + JSESSIONID

    Browser->>EpicAuth: 2. MyChart login & consent approval
    EpicAuth-->>Browser: 302 Redirect to /login/oauth2/code/epic-patient?code=...&state=...

    Browser->>App: 3. GET /login/oauth2/code/epic-patient?code=...&state=... (with JSESSIONID)
    App->>App: Verify state against saved OAuth2AuthorizationRequest
    App->>EpicAuth: 4. POST /oauth2/token (raw Basic Auth + code + code_verifier + redirect_uri)
    EpicAuth-->>App: 200 OK (access_token, id_token, top-level "patient" claim)

    App->>EpicAuth: 5. GET PublicKeys/.../OIDC (JWKS) & verify id_token RS256 + iss/aud/nonce
    App->>App: 6. EpicPatientOidcUserService validates top-level "patient" claim
    App->>DB: Lookup patients by fhir_patient_id
    alt First login (cache miss)
        App->>EpicFhir: GET /Patient/{id} (Bearer access_token)
        EpicFhir-->>App: FHIR Patient resource (name, MRN)
        App->>DB: Insert/link patients row + PATIENT_PROVISIONED audit
    end
    App->>App: Store tokens in OAuth2AuthorizedClientService & create SpineUserPrincipal
    App->>DB: Audit LOGIN_SUCCESS (epic_oidc)
    App-->>Browser: 302 Redirect to /patient
```

### Step-by-Step Breakdown

#### Step 1 — Client Registration & Server-Side Token Storage
* **Spring Security docs:** [OAuth 2.0 Client — Core Interfaces and Classes](https://docs.spring.io/spring-security/reference/servlet/oauth2/client/core.html) · [OAuth 2.0 Login — Core Configuration](https://docs.spring.io/spring-security/reference/servlet/oauth2/login/core.html)
* **Code:** `src/main/java/edu/jefferson/spine/config/EpicOAuth2Config.java`, `src/main/java/edu/jefferson/spine/config/EpicOAuth2Properties.java`, `src/main/resources/application.properties`, `src/main/resources/application-epic.properties`
* `EpicOAuth2Config` (`@Profile("!mock")`) builds the `epic-patient` `ClientRegistration` programmatically:
  * Uses `ClientAuthenticationMethod.CLIENT_SECRET_BASIC` when `EPIC_CLIENT_SECRET` is configured, or falls back to `ClientAuthenticationMethod.NONE` (public PKCE-only) when blank.
  * Requests SMART v1 Phase 1 read-only scopes (`openid`, `fhirUser`, `launch/patient`, `patient/Patient.read`, `patient/Appointment.read`, `patient/ServiceRequest.read`, `patient/DiagnosticReport.read`, `patient/Procedure.read`, `patient/MedicationRequest.read`, `patient/Observation.read`) and omits `offline_access`.
  * Stores issued OAuth2 tokens strictly on the server side in `InMemoryOAuth2AuthorizedClientService` (never exposed in HTML, JavaScript, or client-readable cookies).

#### Step 2 — Authorization Request (`GET /oauth2/authorization/epic-patient`)
* **Spring Security docs:** [OAuth 2.0 Login — Advanced Configuration](https://docs.spring.io/spring-security/reference/servlet/oauth2/login/advanced.html) · [Authorization Grant Support — Authorization Code](https://docs.spring.io/spring-security/reference/servlet/oauth2/client/authorization-grants.html)
* **Code:** `src/main/jte/login.jte`, `src/main/java/edu/jefferson/spine/security/SmartAuthorizationRequestResolver.java`, `src/main/java/edu/jefferson/spine/config/SecurityConfig.java`
* Clicking **Sign in with MyJeffersonHealth** invokes `OAuth2AuthorizationRequestRedirectFilter`, which generates `state` (CSRF protection) and `nonce` (OIDC replay protection) and saves the pending `OAuth2AuthorizationRequest` in the `HttpSession`.
* `SmartAuthorizationRequestResolver` wraps `DefaultOAuth2AuthorizationRequestResolver` to attach:
  1. **PKCE (`S256`)** via `OAuth2AuthorizationRequestCustomizers.withPkce()` (`code_challenge` + `code_challenge_method=S256`; `code_verifier` remains in session).
  2. **`aud=<spine.fhir.base-url>`** (`https://fhir.epic.com/interconnect-fhir-oauth/api/FHIR/R4`), required by Epic's SMART on FHIR authorize endpoint.

#### Step 3 — Callback & Authorization Code Token Exchange (`GET /login/oauth2/code/epic-patient`)
* **Spring Security docs:** [OAuth 2.0 Login — Advanced Configuration (Redirection & Token Endpoints)](https://docs.spring.io/spring-security/reference/servlet/oauth2/login/advanced.html)
* **Code:** `src/main/java/edu/jefferson/spine/config/EpicOAuth2Config.java`, `src/main/java/edu/jefferson/spine/config/SecurityConfig.java`
* `OAuth2LoginAuthenticationFilter` intercepts Epic's callback, validates `state` against the saved session request, and delegates to `OidcAuthorizationCodeAuthenticationProvider` (selected because `openid` is in scope).
* `epicAuthorizationCodeTokenResponseClient()` (`RestClientAuthorizationCodeTokenResponseClient`) posts `grant_type=authorization_code`, `code`, `redirect_uri`, and `code_verifier` to Epic's `/oauth2/token`.
* **Epic Basic Auth nuance:** Spring Security's `DefaultOAuth2TokenRequestHeadersConverter` URL-encodes client credentials before Base64-encoding `Authorization: Basic` by default (per RFC 6749 §2.3.1), which alters `+`, `/`, and `==` in Epic's 88-character Base64 secrets. `EpicOAuth2Config` calls `converter.setEncodeClientCredentials(false)` so raw `base64(client_id:client_secret)` is sent as Epic expects.

#### Step 4 — OIDC `id_token` Signature & Claim Verification
* **Spring Security docs:** [OAuth 2.0 Login — Advanced Configuration (ID Token Signature Verification)](https://docs.spring.io/spring-security/reference/servlet/oauth2/login/advanced.html)
* **Code:** `src/main/resources/application.properties`, `src/main/resources/application-epic.properties`
* `OidcAuthorizationCodeAuthenticationProvider` validates the returned `id_token` JWT via `OidcIdTokenDecoderFactory` and `NimbusJwtDecoder`:
  * Fetches Epic's RSA public keys from `spine.epic.jwk-set-uri` (sandbox default discovered from Epic's `/.well-known/openid-configuration`: `https://fhir.epic.com/interconnect-fhir-oauth/api/epic/2019/Security/Open/PublicKeys/530027/OIDC`) and verifies the `RS256` signature.
  * Verifies `iss` equals `spine.epic.issuer-uri` (`https://fhir.epic.com/interconnect-fhir-oauth/oauth2`), `aud` contains `clientId`, `exp` is valid, and `nonce` matches the original authorization request.

#### Step 5 — Proxy-Safe Patient Resolution & JIT Provisioning
* **Spring Security docs:** [OAuth 2.0 Login — Advanced Configuration (OpenID Connect 1.0 UserService)](https://docs.spring.io/spring-security/reference/servlet/oauth2/login/advanced.html)
* **Code:** `src/main/java/edu/jefferson/spine/security/EpicPatientOidcUserService.java`, `src/main/java/edu/jefferson/spine/identity/PatientIdentityService.java`, `src/main/java/edu/jefferson/spine/fhir/EpicFhirPatientGateway.java`, `src/main/java/edu/jefferson/spine/identity/SpineUserPrincipal.java`
* `EpicPatientOidcUserService` enforces Epic SMART Standalone Launch and HIPAA proxy isolation rules:
  1. Requires a non-blank top-level `"patient"` claim in `userRequest.getAdditionalParameters()` (failing with `missing_patient_context` if absent). It **never** derives the active patient from `id_token.sub`, preserving MyChart proxy safety where the authenticated caller (`actorSubject` / `actorFhirUser`) may be a caregiver/spouse accessing a patient's chart.
  2. Delegates to Spring's default `OidcUserService` to build the base `OidcUser` from the verified `id_token`.
  3. Calls `PatientIdentityService.resolveOrProvisionPatient(...)`:
     * Checks local PostgreSQL `patients` by `fhir_patient_id`.
     * On first sign-in (cache miss), fetches live Epic FHIR R4 `GET /Patient/{id}` via `EpicFhirPatientGateway`, converges on an existing `(mrn_system, mrn_value)` row if present or inserts a new UUID `patients` row caching `mrn_system`, `mrn_value`, and `display_name`, and publishes `PatientProvisionedEvent` (audited `AFTER_COMMIT` in a `REQUIRES_NEW` transaction).
  4. Returns a `SpineUserPrincipal` with authority `ROLE_PATIENT`. Spring persists the `OAuth2AuthenticationToken` in the session, saves tokens in `OAuth2AuthorizedClientService`, fires `InteractiveAuthenticationSuccessEvent` (recorded as `LOGIN_SUCCESS` by `SecurityAuditListener`), and redirects to `/patient`.

#### Step 6 — Failure Handling, Upstream 401 Expiry & Logout
* **Auth failures:** `EpicAuthFailureHandler` (`src/main/java/edu/jefferson/spine/security/EpicAuthFailureHandler.java`) maps any `AuthenticationException` to an allowlisted code (`access_denied`, `missing_patient_context`, `fhir_unavailable`, `session_expired`, or `auth_failed`), logs only non-PHI diagnostic fields (`safeCode`, `oauthErrorCode`, `exceptionType`, `causeType`, `upstreamStatus`), writes a `LOGIN_FAILURE` row to `audit_events`, and redirects to `/login?error=<safeCode>`.
* **Upstream FHIR `401`:** `FhirUnauthorizedExceptionHandler` (`src/main/java/edu/jefferson/spine/security/FhirUnauthorizedExceptionHandler.java`) invalidates the HTTP session, removes the stored `OAuth2AuthorizedClient`, and redirects to `/login?error=session_expired` (or returns HTTP `401` + `HX-Redirect: /login` for HTMX requests).
* **Logout:** `POST /logout` runs `EpicLogoutHandler` (`src/main/java/edu/jefferson/spine/security/EpicLogoutHandler.java`) to purge server-side OAuth2 tokens, invalidates the HTTP session, deletes `JSESSIONID`, records `LOGOUT` via `SecurityAuditListener`, and redirects to `/login?loggedOut`.

---

## 2. Security Filter Chain Configuration

The application registers two `SecurityFilterChain` beans ordered by `@Order` (Spring Security selects the **first** chain whose matcher matches the request — see [Spring Security Servlet Architecture](https://docs.spring.io/spring-security/reference/servlet/architecture.html#servlet-securityfilterchain)):

1. **`@Order(1)` — `DevPersonaSecurityConfig`** (`src/main/java/edu/jefferson/spine/config/DevPersonaSecurityConfig.java`, `@Profile("dev")` only): matches `/dev/**`, permits `/dev/login` and `/dev/session`, and applies the same strict security headers and HTMX `403` handler. Outside `dev`, this chain does not exist and `/dev/**` falls through to the main chain as authenticated-only (and unmapped).
2. **`@Order(2)` — `SecurityConfig`** (`src/main/java/edu/jefferson/spine/config/SecurityConfig.java`): catch-all chain for all other requests.

### Every DSL Call in `SecurityConfig`

#### `.authorizeHttpRequests(...)`
Configures `AuthorizationFilter` ([Authorize HTTP Requests](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html)). Rules match top-to-bottom (first match wins):

| Rule | Purpose |
|---|---|
| `.requestMatchers("/", "/login", "/error", "/css/**", "/js/**", "/fonts/**", "/actuator/health").permitAll()` | Public root redirect, sign-in view, error handler, self-hosted static assets, and liveness/readiness health endpoint. |
| `.requestMatchers("/patient/**").hasAuthority("ROLE_PATIENT")` | Enforces patient namespace isolation; controllers resolve the active patient strictly from `SpineUserPrincipal`. |
| `.requestMatchers("/surgeon/**").hasAuthority("ROLE_SURGEON")` | Restricts surgeon command views to `ROLE_SURGEON`. |
| `.requestMatchers("/navigator/**").hasAuthority("ROLE_NAVIGATOR")` | Restricts nurse navigator triage views to `ROLE_NAVIGATOR`. |
| `.anyRequest().authenticated()` | Default-deny fallback for every unmatched route. |

#### `.headers(...)`
Configures `HeaderWriterFilter` ([Security HTTP Response Headers](https://docs.spring.io/spring-security/reference/servlet/exploits/headers.html)):

| Call | Header & Rationale |
|---|---|
| `.frameOptions(frame -> frame.deny())` | `X-Frame-Options: DENY` — prevents clickjacking in legacy browsers. |
| `.xssProtection(xss -> xss.headerValue(DISABLED))` | `X-XSS-Protection: 0` — disables legacy browser XSS auditors per OWASP/Spring guidance; XSS mitigation is enforced via CSP. |
| `.contentSecurityPolicy(csp -> csp.policyDirectives(CSP_POLICY))` | `Content-Security-Policy: default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'` — blocks inline `<script>`/external CDNs and forbids framing. |

Spring Security also keeps `X-Content-Type-Options: nosniff` and `Cache-Control: no-cache, no-store, max-age=0, must-revalidate` enabled by default on dynamic responses.

#### `.exceptionHandling(...)`
Configures `ExceptionTranslationFilter` with HTMX-aware handlers:

| Call | Behavior |
|---|---|
| `.authenticationEntryPoint(htmxAuthenticationEntryPoint)` | Normal browser requests get a `302` redirect to `/login`; HTMX requests (`HX-Request: true`) receive HTTP `401` with `HX-Redirect: /login` so HTMX performs a full-page navigation instead of swapping the login page into a partial. |
| `.accessDeniedHandler(htmxAccessDeniedHandler)` | Normal requests get HTTP `403`; HTMX requests receive HTTP `403` with `HX-Retarget: #global-alert`, `HX-Reswap: innerHTML`, and an HTML-escaped localized alert fragment. |

#### `.logout(...)`
Configures `LogoutFilter` ([Handling Logouts](https://docs.spring.io/spring-security/reference/servlet/authentication/logout.html)):

| Call | Effect |
|---|---|
| `.logoutUrl("/logout")` | Accepts CSRF-protected `POST /logout`. |
| `.addLogoutHandler(epicLogoutHandler)` | Purges stored server-side tokens from `OAuth2AuthorizedClientService` before clearing authentication. |
| `.invalidateHttpSession(true)` | Destroys the server-side HTTP session. |
| `.deleteCookies("JSESSIONID")` | Expires the browser session cookie. |
| `.logoutSuccessUrl("/login?loggedOut")` | Redirects to `/login?loggedOut` and triggers `LogoutSuccessEvent` auditing. |

#### `if (repo != null) { http.oauth2Login(...) }`
Conditionally enabled only when `ClientRegistrationRepository` is present (`@Profile("!mock")`). Configures [OAuth 2.0 Login Advanced Configuration](https://docs.spring.io/spring-security/reference/servlet/oauth2/login/advanced.html):

| Call | Effect |
|---|---|
| `.loginPage("/login")` | Renders our JTE `/login` page instead of Spring's generated login page. |
| `.authorizationEndpoint(end -> end.authorizationRequestResolver(resolver))` | Attaches `SmartAuthorizationRequestResolver` (PKCE `S256` + `aud=<fhir-base-url>`). |
| `.tokenEndpoint(token -> token.accessTokenResponseClient(tokenClient))` | Attaches `epicAuthorizationCodeTokenResponseClient()` (disables Basic Auth URL-encoding for Epic Base64 secrets). |
| `.userInfoEndpoint(userInfo -> userInfo.oidcUserService(epicPatientOidcUserService))` | Attaches `EpicPatientOidcUserService` (enforces `"patient"` claim, proxy isolation, FHIR `GET /Patient/{id}`, local `patients` linking). |
| `.failureHandler(epicAuthFailureHandler)` | Attaches `EpicAuthFailureHandler` (safe allowlisted error redirects + `LOGIN_FAILURE` audit). |
| `.defaultSuccessUrl("/patient", true)` | Always lands authenticated Epic patients on `/patient` (`alwaysUse = true`). |

#### Implicit Spring Security Defaults Preserved
Because `SecurityConfig` does not disable them, `http.build()` also keeps:
* **`CsrfFilter`** — synchronizer token CSRF protection on all state-changing requests (forms use `components/csrfHiddenInput.jte`; HTMX sends `X-CSRF-TOKEN` via `src/main/resources/static/js/app.js`).
* **`SecurityContextHolderFilter` & `SessionManagementFilter`** — persists `SpineUserPrincipal` in the server-side `HttpSession` (`15m` idle timeout and `Secure` cookie in `prod`; `30m` and plain HTTP in `dev`).

---

## 3. Orthogonal Profile Matrix

Environment profiles (`prod` vs. `dev`) are orthogonal to auth/FHIR backend profiles (`epic` vs. `mock`). `ProfileSafetyValidator` (`src/main/java/edu/jefferson/spine/config/ProfileSafetyValidator.java`) fails startup immediately if `mock` is active without `dev`.

| Active Profiles | Patient Auth | Clinician (`Surgeon` / `Navigator`) Auth | `/dev/**` Chain |
|---|---|---|---|
| Default (`prod`) | Epic SMART OAuth 2.0 / OIDC | Deferred (Entra / Epic Backend Services) | Inactive |
| `dev,epic` | Epic SMART OAuth 2.0 / OIDC | Mock personas via `/dev/login` | Active (`@Order(1)`) |
| `dev,mock` | Mock persona (`Elena Vance`) via `/dev/login` | Mock personas via `/dev/login` | Active (`@Order(1)`) |
| `mock` without `dev` | **Blocked — fails fast on startup** | **Blocked** | — |
