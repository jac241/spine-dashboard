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
 * Verifies Flyway {@code V1__create_identity_and_audit.sql}, {@code V2__create_spring_session.sql},
 * {@code V3__create_physical_therapy_logging.sql}, {@code V4__rename_physical_therapy_tables.sql},
 * {@code V5__create_pain_management_manual_visits.sql}, and
 * {@code V6__create_pain_management_manual_procedures.sql} schema tables, checksums, constraints,
 * and indexes against real Testcontainers PostgreSQL.
 */
class SchemaMigrationTest extends AbstractWebIntegrationTest {

    @Test
    void v1ThroughV4CreateAndRenameIdentityAuditSessionAndPhysicalTherapyTables() {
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
                        "pain_management_manual_procedures",
                        "pain_management_manual_visits",
                        "patients",
                        "physical_therapy_epic_session_ratings",
                        "physical_therapy_manual_sessions",
                        "spring_session",
                        "spring_session_attributes")
                .doesNotContain("pt_manual_sessions", "pt_epic_session_ratings", "pt_locations", "pt_relief_checkins");

        Boolean v5Applied = jdbcTemplate.queryForObject(
                "SELECT success FROM flyway_schema_history WHERE version = '5'", Boolean.class);
        assertThat(v5Applied).isTrue();

        Boolean v6Applied = jdbcTemplate.queryForObject(
                "SELECT success FROM flyway_schema_history WHERE version = '6'", Boolean.class);
        assertThat(v6Applied).isTrue();

        List<@Nullable String> painProcedureColumns = jdbcTemplate.queryForList("""
                SELECT column_name
                FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'pain_management_manual_procedures'
                ORDER BY ordinal_position
                """, String.class);
        assertThat(painProcedureColumns)
                .containsExactly(
                        "id",
                        "patient_id",
                        "procedure_type",
                        "spinal_level",
                        "laterality",
                        "procedure_date",
                        "relief_level",
                        "relief_still_active",
                        "relief_duration_value",
                        "relief_duration_unit",
                        "clinic_name",
                        "performer_name",
                        "created_at",
                        "updated_at",
                        "created_by",
                        "updated_by");

        List<@Nullable String> painProcedureConstraints = jdbcTemplate.queryForList("""
                SELECT constraint_name
                FROM information_schema.table_constraints
                WHERE table_schema = 'public' AND table_name = 'pain_management_manual_procedures'
                """, String.class);
        assertThat(painProcedureConstraints).contains("chk_pain_management_manual_procedure_duration");

        List<@Nullable String> painProcedureIndexes = jdbcTemplate.queryForList("""
                SELECT indexname
                FROM pg_indexes
                WHERE schemaname = 'public' AND tablename = 'pain_management_manual_procedures'
                """, String.class);
        assertThat(painProcedureIndexes).contains("idx_pain_management_manual_procedures_patient_date");

        List<@Nullable String> painColumns = jdbcTemplate.queryForList("""
                SELECT column_name
                FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'pain_management_manual_visits'
                ORDER BY ordinal_position
                """, String.class);
        assertThat(painColumns)
                .containsExactly(
                        "id",
                        "patient_id",
                        "visit_date",
                        "visit_time",
                        "clinic_name",
                        "specialist_name",
                        "notes",
                        "created_at",
                        "updated_at",
                        "created_by",
                        "updated_by")
                .doesNotContain("visit_timing");

        List<@Nullable String> painConstraints = jdbcTemplate.queryForList("""
                SELECT constraint_name
                FROM information_schema.table_constraints
                WHERE table_schema = 'public' AND table_name = 'pain_management_manual_visits'
                """, String.class);
        assertThat(painConstraints).doesNotContain("chk_pain_management_manual_visit_timing");

        List<@Nullable String> painIndexes = jdbcTemplate.queryForList("""
                SELECT indexname
                FROM pg_indexes
                WHERE schemaname = 'public' AND tablename = 'pain_management_manual_visits'
                """, String.class);
        assertThat(painIndexes).contains("idx_pain_management_manual_visits_patient_date");

        Integer v3Checksum = jdbcTemplate.queryForObject(
                "SELECT checksum FROM flyway_schema_history WHERE version = '3' AND success = true", Integer.class);
        assertThat(v3Checksum).isEqualTo(-856232534);

        Boolean v4Applied = jdbcTemplate.queryForObject(
                "SELECT success FROM flyway_schema_history WHERE version = '4'", Boolean.class);
        assertThat(v4Applied).isTrue();

        List<@Nullable String> sessionIndexes = jdbcTemplate.queryForList("""
                SELECT indexname
                FROM pg_indexes
                WHERE schemaname = 'public' AND tablename = 'spring_session'
                """, String.class);

        assertThat(sessionIndexes).contains("spring_session_ix1", "spring_session_ix2", "spring_session_ix3");

        List<@Nullable String> manualIndexes = jdbcTemplate.queryForList("""
                SELECT indexname
                FROM pg_indexes
                WHERE schemaname = 'public' AND tablename = 'physical_therapy_manual_sessions'
                """, String.class);
        assertThat(manualIndexes).contains("idx_physical_therapy_manual_sessions_patient_date");

        List<@Nullable String> epicRatingIndexes = jdbcTemplate.queryForList("""
                SELECT indexname
                FROM pg_indexes
                WHERE schemaname = 'public' AND tablename = 'physical_therapy_epic_session_ratings'
                """, String.class);
        assertThat(epicRatingIndexes).contains("idx_physical_therapy_epic_session_ratings_patient");
    }

    @Test
    void ptManualSessionsEnforcesReliefCheckAndAllowsFutureModalityStrings() {
        UUID patientId = insertPatient("fhir-pt-manual-schema", "MRN-PTM-1");

        // Valid relief outcome/percent pairs
        insertManualSession(patientId, "MCKENZIE_EXTENSION_CORE", "IMPROVED", 5);
        insertManualSession(patientId, "LUMBAR_STABILIZATION", "IMPROVED", 40);
        insertManualSession(patientId, "AQUATIC_THERAPY", "IMPROVED", 100);
        insertManualSession(patientId, "UNSURE", "NO_CHANGE", 0);
        insertManualSession(patientId, "OTHER_HOME_PROGRAM", "WORSE", 0);

        // No rigid DB check constraint on modality
        insertManualSession(patientId, "FUTURE_MODALITY", "IMPROVED", 25);

        Integer count =
                jdbcTemplate.queryForObject("SELECT count(*) FROM physical_therapy_manual_sessions", Integer.class);
        assertThat(count).isEqualTo(6);

        // Invalid relief outcome/percent pairs
        assertThatThrownBy(() -> insertManualSession(patientId, "UNSURE", "IMPROVED", 0))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertManualSession(patientId, "UNSURE", "IMPROVED", 42))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertManualSession(patientId, "UNSURE", "NO_CHANGE", 20))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertManualSession(patientId, "UNSURE", "WORSE", 10))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void ptEpicSessionRatingsEnforcesUniquePatientAppointmentAndReliefCheck() {
        UUID patientOne = insertPatient("fhir-pt-epic-schema-1", "MRN-PTE-1");
        UUID patientTwo = insertPatient("fhir-pt-epic-schema-2", "MRN-PTE-2");

        insertEpicRating(patientOne, "appt-shared-1", "IMPROVED", 40);
        // Same patient + appointment ID rejected
        assertThatThrownBy(() -> insertEpicRating(patientOne, "appt-shared-1", "NO_CHANGE", 0))
                .isInstanceOf(DataIntegrityViolationException.class);
        // Distinct patient with same FHIR appointment ID coexists cleanly
        insertEpicRating(patientTwo, "appt-shared-1", "WORSE", 0);

        // Invalid relief outcome/percent pairs
        assertThatThrownBy(() -> insertEpicRating(patientOne, "appt-bad-1", "IMPROVED", 0))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertEpicRating(patientOne, "appt-bad-2", "IMPROVED", 17))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertEpicRating(patientOne, "appt-bad-3", "NO_CHANGE", 5))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertEpicRating(patientOne, "appt-bad-4", "WORSE", 15))
                .isInstanceOf(DataIntegrityViolationException.class);

        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM physical_therapy_epic_session_ratings", Integer.class);
        assertThat(count).isEqualTo(2);
    }

    @Test
    void painManualProceduresEnforcesDurationCheckAndAllowsFutureProcedureTypeStrings() {
        UUID patientId = insertPatient("fhir-pain-proc-schema", "MRN-PMP-1");

        // Valid duration combinations + evolving procedure_type string
        insertManualProcedure(patientId, "EPIDURAL_STEROID_INJECTION", "NO_RELIEF", false, null, null);
        insertManualProcedure(patientId, "MEDIAL_BRANCH_BLOCK", "SIGNIFICANT", true, null, null);
        insertManualProcedure(patientId, "RADIOFREQUENCY_ABLATION", "PARTIAL", false, null, null);
        insertManualProcedure(patientId, "MILD_PROCEDURE", "MINIMAL", false, 6, "WEEKS");
        insertManualProcedure(patientId, "FUTURE_PROCEDURE", "SIGNIFICANT", false, 3, "MONTHS");

        Integer count =
                jdbcTemplate.queryForObject("SELECT count(*) FROM pain_management_manual_procedures", Integer.class);
        assertThat(count).isEqualTo(5);

        // Invalid cross-column duration combinations rejected by chk_pain_management_manual_procedure_duration
        assertThatThrownBy(() -> insertManualProcedure(patientId, "UNSURE", "NO_RELIEF", true, null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertManualProcedure(patientId, "UNSURE", "NO_RELIEF", false, 2, "WEEKS"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertManualProcedure(patientId, "UNSURE", "SIGNIFICANT", true, 3, "WEEKS"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertManualProcedure(patientId, "UNSURE", "PARTIAL", false, 0, "DAYS"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertManualProcedure(patientId, "UNSURE", "PARTIAL", false, 4, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertManualProcedure(patientId, "UNSURE", "PARTIAL", false, null, "MONTHS"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private void insertManualProcedure(
            UUID patientId,
            String procedureType,
            String reliefLevel,
            boolean reliefStillActive,
            @Nullable Integer reliefDurationValue,
            @Nullable String reliefDurationUnit) {
        jdbcTemplate.update(
                """
                INSERT INTO pain_management_manual_procedures (
                    id, patient_id, procedure_type, spinal_level, laterality, procedure_date,
                    relief_level, relief_still_active, relief_duration_value, relief_duration_unit,
                    clinic_name, performer_name, created_at, updated_at, created_by, updated_by
                )
                VALUES (?, ?, ?, NULL, NULL, CURRENT_DATE, ?, ?, ?, ?, NULL, NULL, now(), now(), 'actor', 'actor')
                """,
                UUID.randomUUID(),
                patientId,
                procedureType,
                reliefLevel,
                reliefStillActive,
                reliefDurationValue,
                reliefDurationUnit);
    }

    private UUID insertPatient(String fhirId, String mrn) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO patients (id, fhir_patient_id, mrn_system, mrn_value, display_name, created_at, updated_at, created_by, updated_by)
                VALUES (?, ?, 'urn:oid:jefferson', ?, 'Test Patient', now(), now(), 'system', 'system')
                """, id, fhirId, mrn);
        return id;
    }

    private void insertManualSession(UUID patientId, String modality, String outcome, int percent) {
        jdbcTemplate.update("""
                INSERT INTO physical_therapy_manual_sessions (
                    id, patient_id, visit_date, modality, clinic_name, therapist_name,
                    relief_outcome, relief_percent, created_at, updated_at, created_by, updated_by
                )
                VALUES (?, ?, CURRENT_DATE, ?, 'Moss-Magee PT', NULL, ?, ?, now(), now(), 'actor', 'actor')
                """, UUID.randomUUID(), patientId, modality, outcome, percent);
    }

    private void insertEpicRating(UUID patientId, String fhirAppointmentId, String outcome, int percent) {
        jdbcTemplate.update("""
                INSERT INTO physical_therapy_epic_session_ratings (
                    id, patient_id, fhir_appointment_id,
                    relief_outcome, relief_percent, created_at, updated_at, created_by, updated_by
                )
                VALUES (?, ?, ?, ?, ?, now(), now(), 'actor', 'actor')
                """, UUID.randomUUID(), patientId, fhirAppointmentId, outcome, percent);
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
