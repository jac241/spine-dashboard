# Spec Delta

## Purpose

Upgrades the application build and runtime target from Java 25 LTS to Java 27 with `--enable-preview` so the outpatient FHIR orchestration layer can use JEP 533 `StructuredTaskScope` (with a zero-API-change path to JDK 28 JEP 543 final).

## MODIFIED Requirements

### Requirement: Runnable Spring Boot Maven Foundation
The system SHALL build and run as a Maven-managed Spring Boot `4.2.1` web application on Java 27 with `--enable-preview` (enabling JEP 533 `StructuredTaskScope`) via `./mvnw`, passing `--enable-preview` consistently across `maven-compiler-plugin`, `maven-surefire-plugin`, `maven-javadoc-plugin`, and `spring-boot-maven-plugin`. It SHALL render HTML with locally hosted HTMX, external vanilla JS (`/js/app.js`), and self-hosted fonts/icons with zero external runtime CDN dependencies, expose `/actuator/health`, and manage local PostgreSQL via Docker Compose integration.

#### Scenario: Clean build and health check
- **WHEN** a developer runs `./mvnw verify` on Java 27 with Docker available
- **THEN** the project compiles with `--enable-preview`, passes automated tests and Javadoc doclint under `--enable-preview`, starts against PostgreSQL, and `GET /actuator/health` returns HTTP `200` with status `UP`

#### Scenario: Zero external CDN assets on rendered pages
- **WHEN** an unauthenticated user loads `GET /login`
- **THEN** the HTML references only application-served stylesheet, font, and script paths (`/css/...`, `/fonts/...`, `/js/...`) with no references to `cdn.tailwindcss.com`, `fonts.googleapis.com`, or `unpkg.com`

### Requirement: Simplified Local Dev Watch Loop and IntelliJ Run Configurations
Local development SHALL run directly on `http://localhost:8085` using a Spring Boot dev server alongside a `tailwindcss --watch` process without a reverse proxy, supporting immediate manual browser refresh after `.jte` or CSS edits. Shareable IntelliJ `.run/` configurations SHALL launch the app (`dev,mock` and `dev,epic` with `--enable-preview` VM parameters), the Tailwind watcher, and a Compound configuration running both together.

#### Scenario: Template and CSS edits reflect on localhost:8085 refresh
- **WHEN** the app runs under `dev` alongside the Tailwind watcher and a `.jte` template or CSS file is saved
- **THEN** Tailwind overwrites `target/classes/static/css/app.css` with zero HTTP cache period and refreshing `http://localhost:8085` displays the updated page without port mismatches

#### Scenario: One-click IntelliJ compound launch
- **WHEN** a developer opens the repository in IntelliJ IDEA
- **THEN** `.run/` contains shareable configurations for the Spring Boot dev server (`SpineDashboard (dev,mock)` and `SpineDashboard (dev,epic)` configured with `--enable-preview` VM parameters), the Tailwind watch command, and a Compound configuration launching app plus watcher together
