package edu.jefferson.spine.identity;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Verifies JPA {@code @EnableJpaAuditing} populates row-level metadata with the authenticated
 * actor subject or {@code "system"} when unauthenticated.
 */
class JpaAuditingTest extends AbstractWebIntegrationTest {

    @Autowired
    private PatientRepository patientRepository;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void stampsSystemWhenUnauthenticated() {
        SecurityContextHolder.clearContext();
        PatientEntity saved = patientRepository.saveAndFlush(
                new PatientEntity("fhir-sys-1", "urn:oid:jefferson", "MRN-SYS", "System Patient"));

        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
        assertThat(saved.getCreatedBy()).isEqualTo("system");
        assertThat(saved.getUpdatedBy()).isEqualTo("system");
    }

    @Test
    void stampsAuthenticatedActorSubjectOnInsertAndUpdate() {
        SpineUserPrincipal creator = SpineUserPrincipal.forMockPersona(
                UUID.randomUUID(), "fhir-creator", "proxy-spouse-1", SpineUserPrincipal.ROLE_PATIENT, "Jordan Vance");
        SecurityContextHolder.getContext()
                .setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(creator, null, creator.getAuthorities()));

        PatientEntity saved = patientRepository.saveAndFlush(
                new PatientEntity("fhir-auth-1", "urn:oid:jefferson", "MRN-AUTH", "Elena Vance"));
        assertThat(saved.getCreatedBy()).isEqualTo("proxy-spouse-1");
        assertThat(saved.getUpdatedBy()).isEqualTo("proxy-spouse-1");

        SpineUserPrincipal updater = SpineUserPrincipal.forMockPersona(
                null, null, "dr-thorne-md", SpineUserPrincipal.ROLE_SURGEON, "Dr. Marcus Thorne");
        SecurityContextHolder.getContext()
                .setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(updater, null, updater.getAuthorities()));

        saved.recordLogin(Instant.now());
        PatientEntity updated = patientRepository.saveAndFlush(saved);
        assertThat(updated.getCreatedBy()).isEqualTo("proxy-spouse-1");
        assertThat(updated.getUpdatedBy()).isEqualTo("dr-thorne-md");
    }
}
