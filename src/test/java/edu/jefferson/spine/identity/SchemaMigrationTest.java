package edu.jefferson.spine.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Verifies Flyway {@code V1__create_identity_and_audit.sql} schema tables, constraints, and indexes
 * against real Testcontainers PostgreSQL.
 */
class SchemaMigrationTest extends AbstractWebIntegrationTest {

    @Test
    void v1AndV2CreateIdentityAuditAndSpringSessionTables() {
        List<@Nullable String> tables = jdbcTemplate.queryForList("""
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = 'public'
                ORDER BY table_name
                """, String.class);

        assertThat(tables)
                .containsExactly(
                        "audit_events",
                        "flyway_schema_history",
                        "patients",
                        "spring_session",
                        "spring_session_attributes");

        List<@Nullable String> sessionIndexes = jdbcTemplate.queryForList("""
                SELECT indexname
                FROM pg_indexes
                WHERE schemaname = 'public' AND tablename = 'spring_session'
                """, String.class);

        assertThat(sessionIndexes).contains("spring_session_ix1", "spring_session_ix2", "spring_session_ix3");
    }

    @Test
    void enforcesUniqueFhirPatientIdAndCompositeMrnAndAllowsNullMrns() {
        jdbcTemplate.update("""
                INSERT INTO patients (id, fhir_patient_id, mrn_system, mrn_value, display_name, created_at, updated_at, created_by, updated_by)
                VALUES (?, 'fhir-1', 'urn:oid:jefferson', 'MRN-1', 'Elena Vance', now(), now(), 'system', 'system')
                """, UUID.randomUUID());

        assertThatThrownBy(() -> jdbcTemplate.update("""
                        INSERT INTO patients (id, fhir_patient_id, mrn_system, mrn_value, display_name, created_at, updated_at, created_by, updated_by)
                        VALUES (?, 'fhir-1', 'urn:oid:jefferson', 'MRN-2', 'Dup FHIR', now(), now(), 'system', 'system')
                        """, UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> jdbcTemplate.update("""
                        INSERT INTO patients (id, fhir_patient_id, mrn_system, mrn_value, display_name, created_at, updated_at, created_by, updated_by)
                        VALUES (?, 'fhir-2', 'urn:oid:jefferson', 'MRN-1', 'Dup MRN', now(), now(), 'system', 'system')
                        """, UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Two sandbox patients with null MRNs must coexist cleanly
        jdbcTemplate.update("""
                INSERT INTO patients (id, fhir_patient_id, mrn_system, mrn_value, display_name, created_at, updated_at, created_by, updated_by)
                VALUES (?, 'fhir-null-1', NULL, NULL, 'Sandbox One', now(), now(), 'system', 'system')
                """, UUID.randomUUID());
        jdbcTemplate.update("""
                INSERT INTO patients (id, fhir_patient_id, mrn_system, mrn_value, display_name, created_at, updated_at, created_by, updated_by)
                VALUES (?, 'fhir-null-2', NULL, NULL, 'Sandbox Two', now(), now(), 'system', 'system')
                """, UUID.randomUUID());

        Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM patients", Integer.class);
        assertThat(count).isEqualTo(3);
    }

    @Test
    void createsExpectedAuditEventIndexes() {
        List<@Nullable String> indexes = jdbcTemplate.queryForList("""
                SELECT indexname
                FROM pg_indexes
                WHERE schemaname = 'public' AND tablename = 'audit_events'
                """, String.class);

        assertThat(indexes).contains("idx_audit_events_patient_occurred", "idx_audit_events_type_occurred");
    }
}
