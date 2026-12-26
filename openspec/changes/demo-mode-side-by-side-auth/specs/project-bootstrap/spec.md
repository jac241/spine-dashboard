# Spec Delta

## MODIFIED Requirements

### Requirement: JTE Precompilation, Dev Reload, and Typed Global Page Context
The application SHALL render views using JTE (`src/main/jte/**/*.jte`) with precompilation enabled by default for builds, tests, and `prod`, and runtime development reload enabled under `dev`. A global controller advice SHALL expose a typed `PageContext` containing localization lookup, CSRF token access, asset URL resolution, the nullable current user, and whether demo mode (`spine.demo.enabled`) is active, alongside reusable form CSRF and validation helpers.

#### Scenario: Precompiled templates enforce compile-time type safety
- **WHEN** `./mvnw test-compile -Dskip.frontend=true` runs with default (`prod`/test) settings
- **THEN** templates under `src/main/jte/` are compiled into Java bytecode and any type mismatch or missing parameter fails the Maven build

#### Scenario: Dev profile reloads JTE templates without JVM restart
- **WHEN** the application runs under the `dev` profile and a `.jte` file in `src/main/jte/` is edited and saved
- **THEN** refreshing `http://localhost:8085` renders the updated markup without restarting the server or triggering an IDE Java compile

#### Scenario: Global page context is available to rendered views
- **WHEN** a controller renders any JTE view
- **THEN** the template receives a typed `PageContext` providing localized message lookup, the current CSRF token, fingerprinted asset URL resolution, the authenticated user principal when signed in, and the `demoEnabled` flag reflecting `spine.demo.enabled`

### Requirement: Simplified Local Dev Watch Loop and IntelliJ Run Configurations
Local development SHALL run directly on `http://localhost:8085` using a Spring Boot dev server alongside a `tailwindcss --watch` process without a reverse proxy, supporting immediate manual browser refresh after `.jte` or CSS edits. Because Epic OAuth2 and Demo personas now run side-by-side on the same server, shareable IntelliJ `.run/` configurations SHALL provide a single `SpineDashboard (dev)` launch (with `--enable-preview` VM parameters), the Tailwind watcher, and a single `Dev + Tailwind` compound configuration running both together.

#### Scenario: Template and CSS edits reflect on localhost:8085 refresh
- **WHEN** the app runs under `dev` alongside the Tailwind watcher and a `.jte` template or CSS file is saved
- **THEN** Tailwind overwrites `target/classes/static/css/app.css` with zero HTTP cache period and refreshing `http://localhost:8085` displays the updated page without port mismatches

#### Scenario: One-click IntelliJ compound launch
- **WHEN** a developer opens the repository in IntelliJ IDEA
- **THEN** `.run/` contains shareable configurations for the single Spring Boot dev server (`SpineDashboard (dev)` configured with `--enable-preview` VM parameters), the Tailwind watch command, and a `Dev + Tailwind` compound configuration launching app plus watcher together
