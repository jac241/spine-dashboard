# Spec Delta

## Purpose

Adds PostgreSQL-backed Spring Session JDBC infrastructure tables via Flyway `V2__create_spring_session.sql` while keeping `V1__create_identity_and_audit.sql` unchanged.

## ADDED Requirements

### Requirement: Spring Session JDBC Schema Migration
Flyway migration `V2__create_spring_session.sql` SHALL create the Spring Session PostgreSQL tables (`SPRING_SESSION` and `SPRING_SESSION_ATTRIBUTES`) with primary keys, `ON DELETE CASCADE` foreign key from `SPRING_SESSION_ATTRIBUTES.SESSION_PRIMARY_ID` to `SPRING_SESSION.PRIMARY_ID`, and indexes `SPRING_SESSION_IX1`, `SPRING_SESSION_IX2`, and `SPRING_SESSION_IX3`. `spring.session.jdbc.initialize-schema` SHALL be set to `never` so Flyway owns schema lifecycle exclusively. No clinical workflow tables SHALL be added in `V2`.

#### Scenario: V2 migration applies cleanly alongside V1
- **WHEN** Flyway runs `V1__create_identity_and_audit.sql` and `V2__create_spring_session.sql` against an empty PostgreSQL database
- **THEN** `patients`, `audit_events`, `spring_session`, `spring_session_attributes`, and `flyway_schema_history` exist with indexes `spring_session_ix1`, `spring_session_ix2`, and `spring_session_ix3`
