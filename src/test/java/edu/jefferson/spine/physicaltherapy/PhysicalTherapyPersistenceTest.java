package edu.jefferson.spine.physicaltherapy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientRepository;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Integration tests verifying JPA persistence, automatic {@code AuditingEntityListener} metadata,
 * lookback filtering, cross-patient scoping, and unique constraint enforcement for
 * {@link PhysicalTherapyManualSessionEntity} and {@link PhysicalTherapyEpicSessionRatingEntity}.
 */
class PhysicalTherapyPersistenceTest extends AbstractWebIntegrationTest {

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private PhysicalTherapyManualSessionRepository manualSessionRepository;

    @Autowired
    private PhysicalTherapyEpicSessionRatingRepository epicSessionRatingRepository;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void persistsManualSessionsWithAuditingLookbackFilteringAndPatientIsolation() {
        PatientEntity patientA = patientRepository.saveAndFlush(
                new PatientEntity("fhir-persist-a", "urn:oid:jefferson", "MRN-PA", "Patient A"));
        PatientEntity patientB = patientRepository.saveAndFlush(
                new PatientEntity("fhir-persist-b", "urn:oid:jefferson", "MRN-PB", "Patient B"));

        authenticateAs(patientA, "proxy-actor-a");
        LocalDate today = LocalDate.of(2026, 12, 28);
        PhysicalTherapyManualSessionEntity oldOutOfWindow =
                manualSessionRepository.saveAndFlush(new PhysicalTherapyManualSessionEntity(
                        patientA.getId(),
                        today.minusDays(181),
                        PhysicalTherapyModality.AQUATIC_THERAPY,
                        "Old Clinic",
                        null,
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0)));
        PhysicalTherapyManualSessionEntity olderInWindow =
                manualSessionRepository.saveAndFlush(new PhysicalTherapyManualSessionEntity(
                        patientA.getId(),
                        today.minusDays(10),
                        PhysicalTherapyModality.LUMBAR_STABILIZATION,
                        "Ivy Rehab — South Philly",
                        "Dana Kim, PT",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 30)));
        PhysicalTherapyManualSessionEntity newestInWindow =
                manualSessionRepository.saveAndFlush(new PhysicalTherapyManualSessionEntity(
                        patientA.getId(),
                        today.minusDays(2),
                        PhysicalTherapyModality.MCKENZIE_EXTENSION_CORE,
                        "Moss-Magee PT",
                        null,
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.WORSE, 0)));

        assertThat(newestInWindow.getCreatedAt()).isNotNull();
        assertThat(newestInWindow.getUpdatedAt()).isNotNull();
        assertThat(newestInWindow.getCreatedBy()).isEqualTo("proxy-actor-a");
        assertThat(newestInWindow.getUpdatedBy()).isEqualTo("proxy-actor-a");

        List<PhysicalTherapyManualSessionEntity> windowSessions =
                manualSessionRepository.findByPatientIdAndVisitDateGreaterThanEqualOrderByVisitDateDescCreatedAtDesc(
                        patientA.getId(), today.minusDays(180));
        assertThat(windowSessions)
                .extracting(PhysicalTherapyManualSessionEntity::getId)
                .containsExactly(newestInWindow.getId(), olderInWindow.getId())
                .doesNotContain(oldOutOfWindow.getId());

        // Cross-patient scoped lookup returns empty
        assertThat(manualSessionRepository.findByIdAndPatientId(newestInWindow.getId(), patientB.getId()))
                .isEmpty();
        assertThat(manualSessionRepository.findByIdAndPatientId(newestInWindow.getId(), patientA.getId()))
                .isPresent();

        // Updating stamps updated_by while preserving created_by
        authenticateAs(patientA, "patient-self-a");
        newestInWindow.updateRelief(PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 45));
        PhysicalTherapyManualSessionEntity updated = manualSessionRepository.saveAndFlush(newestInWindow);
        assertThat(updated.getCreatedBy()).isEqualTo("proxy-actor-a");
        assertThat(updated.getUpdatedBy()).isEqualTo("patient-self-a");
        assertThat(updated.toReliefRating())
                .isEqualTo(PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 45));
    }

    @Test
    void persistsEpicRatingsWithAuditingAndUniquePatientAppointmentConstraint() {
        PatientEntity patientA = patientRepository.saveAndFlush(
                new PatientEntity("fhir-epic-a", "urn:oid:jefferson", "MRN-EA", "Patient A"));
        PatientEntity patientB = patientRepository.saveAndFlush(
                new PatientEntity("fhir-epic-b", "urn:oid:jefferson", "MRN-EB", "Patient B"));

        authenticateAs(patientA, "actor-epic-a");
        PhysicalTherapyEpicSessionRatingEntity saved =
                epicSessionRatingRepository.saveAndFlush(new PhysicalTherapyEpicSessionRatingEntity(
                        patientA.getId(),
                        "appt-100",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.IMPROVED, 40)));

        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt()).isNotNull();
        assertThat(saved.getCreatedBy()).isEqualTo("actor-epic-a");
        assertThat(saved.getUpdatedBy()).isEqualTo("actor-epic-a");
        assertThat(epicSessionRatingRepository.findByPatientIdAndFhirAppointmentId(patientA.getId(), "appt-100"))
                .isPresent();
        assertThat(epicSessionRatingRepository.findByPatientIdAndFhirAppointmentId(patientB.getId(), "appt-100"))
                .isEmpty();

        // Duplicate (patient_id, fhir_appointment_id) rejected
        assertThatThrownBy(() -> epicSessionRatingRepository.saveAndFlush(new PhysicalTherapyEpicSessionRatingEntity(
                        patientA.getId(),
                        "appt-100",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0))))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Distinct patient with same fhir_appointment_id allowed
        PhysicalTherapyEpicSessionRatingEntity otherPatient =
                epicSessionRatingRepository.saveAndFlush(new PhysicalTherapyEpicSessionRatingEntity(
                        patientB.getId(),
                        "appt-100",
                        PhysicalTherapyReliefRating.of(PhysicalTherapyReliefOutcome.NO_CHANGE, 0)));
        assertThat(otherPatient.getId()).isNotEqualTo(UUID.fromString("00000000-0000-0000-0000-000000000000"));
    }

    private static void authenticateAs(PatientEntity patient, String actorSubject) {
        SpineUserPrincipal principal = SpineUserPrincipal.forMockPersona(
                patient.getId(),
                patient.getFhirPatientId(),
                actorSubject,
                SpineUserPrincipal.ROLE_PATIENT,
                patient.getDisplayName() != null ? patient.getDisplayName() : "Patient");
        SecurityContextHolder.getContext()
                .setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
    }
}
