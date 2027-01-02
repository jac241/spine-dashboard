package edu.jefferson.spine.audit;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.identity.PatientProvisionedEvent;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;
import org.springframework.security.authentication.event.LogoutSuccessEvent;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.event.AuthorizationDeniedEvent;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Integration tests verifying {@code REQUIRES_NEW} audit persistence and non-PHI allowlisting
 * across {@link AuditService} and {@link SecurityAuditListener}.
 */
class AuditServiceTest extends AbstractWebIntegrationTest {

    @Autowired
    private AuditService auditService;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private SecurityAuditListener securityAuditListener;

    @Autowired
    private TransactionTemplate tx;

    @Test
    void commitsAuditEventEvenWhenOuterTransactionRollsBack() {
        tx.executeWithoutResult(status -> {
            auditService.record(
                    AuditEventType.LOGIN_FAILURE,
                    "https://fhir.epic.com/interconnect-fhir-oauth/oauth2",
                    "unknown-actor",
                    null,
                    null,
                    null,
                    "127.0.0.1",
                    Map.of(
                            "reasonCode", "missing_patient_context",
                            "access_token", "MUST_BE_STRIPPED",
                            "id_token", "MUST_BE_STRIPPED"));
            status.setRollbackOnly();
        });

        assertThat(auditEventRepository.findAll()).singleElement().satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo(AuditEventType.LOGIN_FAILURE);
            assertThat(event.getDetails())
                    .containsEntry("reasonCode", "missing_patient_context")
                    .doesNotContainKey("access_token")
                    .doesNotContainKey("id_token");
        });
    }

    @Test
    void listenerRecordsSecurityLifecycleAndProvisioningEventsWithoutTokens() {
        UUID patientId = jdbcTemplate.queryForObject("""
                INSERT INTO patients (id, fhir_patient_id, mrn_system, mrn_value, display_name, created_at, updated_at, created_by, updated_by)
                VALUES (?, 'fhir-audit-1', 'urn:oid:jefferson', 'MRN-AUD', 'Elena Vance', now(), now(), 'system', 'system')
                RETURNING id
                """, UUID.class, UUID.randomUUID());
        assertThat(patientId).isNotNull();

        SpineUserPrincipal principal = SpineUserPrincipal.forMockPersona(
                patientId, "fhir-audit-1", "actor-sub-1", SpineUserPrincipal.ROLE_PATIENT, "Elena Vance");
        Authentication auth =
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());

        securityAuditListener.onPatientProvisioned(new PatientProvisionedEvent(
                patientId,
                "fhir-audit-1",
                "https://issuer.example",
                "actor-sub-1",
                "Patient/fhir-audit-1",
                "ROLE_PATIENT"));
        securityAuditListener.onLoginSuccess(new InteractiveAuthenticationSuccessEvent(auth, getClass()));
        securityAuditListener.onLoginFailure(
                new AuthenticationFailureBadCredentialsEvent(auth, new BadCredentialsException("secret-token")));
        securityAuditListener.onAccessDenied(
                new AuthorizationDeniedEvent<>(() -> auth, new Object(), new AuthorizationDecision(false)));
        securityAuditListener.onLogoutSuccess(new LogoutSuccessEvent(auth));

        assertThat(auditEventRepository.findAll())
                .extracting(AuditEventEntity::getEventType)
                .containsExactlyInAnyOrder(
                        AuditEventType.PATIENT_PROVISIONED,
                        AuditEventType.LOGIN_SUCCESS,
                        AuditEventType.LOGIN_FAILURE,
                        AuditEventType.ACCESS_DENIED,
                        AuditEventType.LOGOUT);
    }

    @Test
    void persistsAllowlistedPtDetailsInRequiresNewAndDropsPhiKeys() {
        UUID patientId = jdbcTemplate.queryForObject("""
                INSERT INTO patients (id, fhir_patient_id, mrn_system, mrn_value, display_name, created_at, updated_at, created_by, updated_by)
                VALUES (?, 'fhir-audit-pt', 'urn:oid:jefferson', 'MRN-AUD-PT', 'Maya Brooks', now(), now(), 'system', 'system')
                RETURNING id
                """, UUID.class, UUID.randomUUID());
        assertThat(patientId).isNotNull();
        UUID sessionId = UUID.randomUUID();

        tx.executeWithoutResult(status -> {
            auditService.record(
                    AuditEventType.PHYSICAL_THERAPY_SESSION_LOGGED,
                    "urn:spine:demo",
                    "actor-proxy-sub",
                    "Patient/fhir-audit-pt",
                    SpineUserPrincipal.ROLE_PATIENT,
                    patientId,
                    "127.0.0.1",
                    Map.of(
                            "sessionId", sessionId.toString(),
                            "fhirAppointmentId", "appt-123",
                            "reliefOutcome", "IMPROVED",
                            "sessionSource", "MANUAL",
                            "clinicName", "MUST_BE_STRIPPED",
                            "therapistName", "MUST_BE_STRIPPED",
                            "notes", "MUST_BE_STRIPPED"));
            status.setRollbackOnly();
        });

        assertThat(auditEventRepository.findAll()).singleElement().satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo(AuditEventType.PHYSICAL_THERAPY_SESSION_LOGGED);
            assertThat(event.getPatientId()).isEqualTo(patientId);
            assertThat(event.getActorSubject()).isEqualTo("actor-proxy-sub");
            assertThat(event.getDetails())
                    .containsEntry("sessionId", sessionId.toString())
                    .containsEntry("fhirAppointmentId", "appt-123")
                    .containsEntry("reliefOutcome", "IMPROVED")
                    .containsEntry("sessionSource", "MANUAL")
                    .doesNotContainKeys("clinicName", "therapistName", "notes");
        });
    }

    @Test
    void persistsAllowlistedPainVisitDetailsInRequiresNewAndDropsPhiKeys() {
        UUID patientId = jdbcTemplate.queryForObject("""
                INSERT INTO patients (id, fhir_patient_id, mrn_system, mrn_value, display_name, created_at, updated_at, created_by, updated_by)
                VALUES (?, 'fhir-audit-pain', 'urn:oid:jefferson', 'MRN-AUD-PAIN', 'Elena Vance', now(), now(), 'system', 'system')
                RETURNING id
                """, UUID.class, UUID.randomUUID());
        assertThat(patientId).isNotNull();
        UUID visitId = UUID.randomUUID();

        tx.executeWithoutResult(status -> {
            auditService.record(
                    AuditEventType.PAIN_MANAGEMENT_VISIT_LOGGED,
                    "urn:spine:demo",
                    "actor-proxy-pain",
                    "Patient/fhir-audit-pain",
                    SpineUserPrincipal.ROLE_PATIENT,
                    patientId,
                    "127.0.0.1",
                    Map.of(
                            "visitId", visitId.toString(),
                            "visitTiming", "UPCOMING",
                            "visitSource", "MANUAL",
                            "clinicName", "MUST_BE_STRIPPED",
                            "specialistName", "MUST_BE_STRIPPED",
                            "notes", "MUST_BE_STRIPPED"));
            status.setRollbackOnly();
        });

        assertThat(auditEventRepository.findAll()).singleElement().satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo(AuditEventType.PAIN_MANAGEMENT_VISIT_LOGGED);
            assertThat(event.getPatientId()).isEqualTo(patientId);
            assertThat(event.getActorSubject()).isEqualTo("actor-proxy-pain");
            assertThat(event.getDetails())
                    .containsEntry("visitId", visitId.toString())
                    .containsEntry("visitTiming", "UPCOMING")
                    .containsEntry("visitSource", "MANUAL")
                    .doesNotContainKeys("clinicName", "specialistName", "notes");
        });
    }

    @Test
    void recordInCurrentTransactionRollsBackWithOuterTransactionAndCommitsWhenOuterCommits() {
        UUID patientId = jdbcTemplate.queryForObject("""
                INSERT INTO patients (id, fhir_patient_id, mrn_system, mrn_value, display_name, created_at, updated_at, created_by, updated_by)
                VALUES (?, 'fhir-audit-req', 'urn:oid:jefferson', 'MRN-AUD-REQ', 'Elena Vance', now(), now(), 'system', 'system')
                RETURNING id
                """, UUID.class, UUID.randomUUID());
        assertThat(patientId).isNotNull();
        UUID rolledBackVisitId = UUID.randomUUID();
        UUID committedVisitId = UUID.randomUUID();

        tx.executeWithoutResult(status -> {
            auditService.recordInCurrentTransaction(
                    AuditEventType.PAIN_MANAGEMENT_VISIT_LOGGED,
                    "urn:spine:demo",
                    "actor-req",
                    null,
                    SpineUserPrincipal.ROLE_PATIENT,
                    patientId,
                    "127.0.0.1",
                    Map.of(
                            "visitId", rolledBackVisitId.toString(),
                            "visitTiming", "UPCOMING",
                            "visitSource", "MANUAL",
                            "clinicName", "MUST_BE_STRIPPED"));
            status.setRollbackOnly();
        });
        assertThat(auditEventRepository.findAll()).isEmpty();

        tx.executeWithoutResult(status -> auditService.recordInCurrentTransaction(
                AuditEventType.PAIN_MANAGEMENT_VISIT_UPDATED,
                "urn:spine:demo",
                "actor-req",
                null,
                SpineUserPrincipal.ROLE_PATIENT,
                patientId,
                "127.0.0.1",
                Map.of(
                        "visitId", committedVisitId.toString(),
                        "visitTiming", "PAST",
                        "visitSource", "MANUAL",
                        "specialistName", "MUST_BE_STRIPPED",
                        "notes", "MUST_BE_STRIPPED")));

        assertThat(auditEventRepository.findAll()).singleElement().satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo(AuditEventType.PAIN_MANAGEMENT_VISIT_UPDATED);
            assertThat(event.getDetails())
                    .containsEntry("visitId", committedVisitId.toString())
                    .containsEntry("visitTiming", "PAST")
                    .containsEntry("visitSource", "MANUAL")
                    .doesNotContainKeys("specialistName", "notes");
        });
    }

    @Test
    void recordInCurrentTransactionAcceptsAuditActorFromPrincipalAndPreservesProxyFields() {
        UUID patientId = jdbcTemplate.queryForObject("""
                INSERT INTO patients (id, fhir_patient_id, mrn_system, mrn_value, display_name, created_at, updated_at, created_by, updated_by)
                VALUES (?, 'fhir-audit-actor', 'urn:oid:jefferson', 'MRN-AUD-ACT', 'Elena Vance', now(), now(), 'system', 'system')
                RETURNING id
                """, UUID.class, UUID.randomUUID());
        assertThat(patientId).isNotNull();

        SpineUserPrincipal principal = SpineUserPrincipal.forMockPersona(
                patientId, "fhir-audit-actor", "proxy-actor-sub", SpineUserPrincipal.ROLE_PATIENT, "Elena Vance");
        AuditActor actor = AuditActor.fromPrincipal(principal, "10.0.0.5");
        UUID visitId = UUID.randomUUID();

        tx.executeWithoutResult(status -> auditService.recordInCurrentTransaction(
                AuditEventType.PAIN_MANAGEMENT_VISIT_LOGGED,
                actor,
                patientId,
                Map.of(
                        "visitId", visitId.toString(),
                        "visitTiming", "UPCOMING",
                        "visitSource", "MANUAL",
                        "clinicName", "MUST_BE_STRIPPED")));

        assertThat(auditEventRepository.findAll()).singleElement().satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo(AuditEventType.PAIN_MANAGEMENT_VISIT_LOGGED);
            assertThat(event.getPatientId()).isEqualTo(patientId);
            assertThat(event.getActorIssuer()).isEqualTo(principal.actorIssuer());
            assertThat(event.getActorSubject()).isEqualTo("proxy-actor-sub");
            assertThat(event.getActorFhirUser()).isEqualTo(principal.actorFhirUser());
            assertThat(event.getActorRole()).isEqualTo(SpineUserPrincipal.ROLE_PATIENT);
            assertThat(event.getRemoteIp()).isEqualTo("10.0.0.5");
            assertThat(event.getDetails())
                    .containsEntry("visitId", visitId.toString())
                    .containsEntry("visitTiming", "UPCOMING")
                    .containsEntry("visitSource", "MANUAL")
                    .doesNotContainKey("clinicName");
        });
    }

    @Test
    void recordInCurrentTransactionAllowlistsPainProcedureDetailsAndDropsClinicalFields() {
        UUID patientId = jdbcTemplate.queryForObject("""
                INSERT INTO patients (id, fhir_patient_id, mrn_system, mrn_value, display_name, created_at, updated_at, created_by, updated_by)
                VALUES (?, 'fhir-audit-proc', 'urn:oid:jefferson', 'MRN-AUD-PROC', 'Elena Vance', now(), now(), 'system', 'system')
                RETURNING id
                """, UUID.class, UUID.randomUUID());
        assertThat(patientId).isNotNull();

        SpineUserPrincipal principal = SpineUserPrincipal.forMockPersona(
                patientId, "fhir-audit-proc", "proxy-proc-actor", SpineUserPrincipal.ROLE_PATIENT, "Elena Vance");
        AuditActor actor = AuditActor.fromPrincipal(principal, "10.0.0.8");
        UUID procedureId = UUID.randomUUID();

        Map<String, Object> details = Map.ofEntries(
                Map.entry("procedureId", procedureId.toString()),
                Map.entry("procedureSource", "MANUAL"),
                Map.entry("reliefLevel", "SIGNIFICANT"),
                Map.entry("procedureType", "MUST_BE_STRIPPED"),
                Map.entry("spinalLevel", "MUST_BE_STRIPPED"),
                Map.entry("laterality", "MUST_BE_STRIPPED"),
                Map.entry("clinicName", "MUST_BE_STRIPPED"),
                Map.entry("performerName", "MUST_BE_STRIPPED"),
                Map.entry("reliefStillActive", false),
                Map.entry("reliefDurationValue", 6),
                Map.entry("reliefDurationUnit", "WEEKS"));

        tx.executeWithoutResult(status -> auditService.recordInCurrentTransaction(
                AuditEventType.PAIN_MANAGEMENT_PROCEDURE_LOGGED, actor, patientId, details));

        assertThat(auditEventRepository.findAll()).singleElement().satisfies(event -> {
            assertThat(event.getEventType()).isEqualTo(AuditEventType.PAIN_MANAGEMENT_PROCEDURE_LOGGED);
            assertThat(event.getPatientId()).isEqualTo(patientId);
            assertThat(event.getActorSubject()).isEqualTo("proxy-proc-actor");
            assertThat(event.getDetails())
                    .containsEntry("procedureId", procedureId.toString())
                    .containsEntry("procedureSource", "MANUAL")
                    .containsEntry("reliefLevel", "SIGNIFICANT")
                    .doesNotContainKeys(
                            "procedureType",
                            "spinalLevel",
                            "laterality",
                            "clinicName",
                            "performerName",
                            "reliefStillActive",
                            "reliefDurationValue",
                            "reliefDurationUnit");
        });
    }
}
