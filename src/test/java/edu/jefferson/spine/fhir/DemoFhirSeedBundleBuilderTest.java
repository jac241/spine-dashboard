package edu.jefferson.spine.fhir;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.config.OutpatientProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.hl7.fhir.r4.model.Appointment;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.DiagnosticReport;
import org.hl7.fhir.r4.model.MedicationRequest;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.PractitionerRole;
import org.hl7.fhir.r4.model.Procedure;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.junit.jupiter.api.Test;

/**
 * Unit tests verifying {@link DemoFhirSeedBundleBuilder} produces an idempotent,
 * {@link Clock}-relative, HAPI JPA-searchable R4 transaction bundle covering all 10 Phase 1
 * read-only resource types with deliberate spine and non-spine noise.
 */
class DemoFhirSeedBundleBuilderTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2027-01-01T14:00:00Z"), ZoneOffset.UTC);

    @Test
    void buildsIdempotentTransactionBundleWithAllTenResourceTypesAndSearchInvariants() {
        DemoFhirSeedBundleBuilder builder = new DemoFhirSeedBundleBuilder(FIXED_CLOCK, OutpatientProperties.defaults());

        Bundle bundle = builder.build();

        assertThat(bundle.getType()).isEqualTo(Bundle.BundleType.TRANSACTION);
        assertThat(bundle.getEntry()).isNotEmpty();

        for (Bundle.BundleEntryComponent entry : bundle.getEntry()) {
            Resource resource = entry.getResource();
            assertThat(resource).isNotNull();
            String id = resource.getIdElement().getIdPart();
            assertThat(id).isNotBlank();
            assertThat(entry.getRequest().getMethod()).isEqualTo(Bundle.HTTPVerb.PUT);
            assertThat(entry.getRequest().getUrl()).isEqualTo(resource.fhirType() + "/" + id);
        }

        Set<String> resourceTypes = bundle.getEntry().stream()
                .map(entry -> entry.getResource().fhirType())
                .collect(Collectors.toSet());
        assertThat(resourceTypes)
                .containsExactlyInAnyOrder(
                        "Patient",
                        "Appointment",
                        "Practitioner",
                        "PractitionerRole",
                        "Location",
                        "ServiceRequest",
                        "MedicationRequest",
                        "DiagnosticReport",
                        "Procedure",
                        "Observation");

        List<Patient> patients = resourcesOfType(bundle, Patient.class);
        assertThat(patients)
                .extracting(p -> p.getIdElement().getIdPart())
                .containsExactlyInAnyOrder(
                        DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID,
                        DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID,
                        DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID);
        assertThat(patients)
                .extracting(p -> p.getIdentifierFirstRep().getValue())
                .doesNotHaveDuplicates()
                .containsExactlyInAnyOrder(
                        DemoPersonaFixtures.MOCK_PATIENT_MRN,
                        DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_MRN,
                        DemoPersonaFixtures.MOCK_SURGERY_PATIENT_MRN);

        List<Appointment> appointments = resourcesOfType(bundle, Appointment.class);
        assertThat(appointments).hasSize(13);
        for (Appointment appt : appointments) {
            assertThat(appt.getParticipant())
                    .anyMatch(p -> p.getActor().getReference().startsWith("Patient/"));
            assertThat(appt.getServiceCategory())
                    .anyMatch(cc -> cc.getCoding().stream()
                            .anyMatch(
                                    c -> "http://terminology.hl7.org/CodeSystem/service-category".equals(c.getSystem())
                                            && ("appointment".equals(c.getCode()) || "surgery".equals(c.getCode()))));
            assertThat(appt.getStart().toInstant()).isAfter(FIXED_CLOCK.instant());
        }

        // Verify deliberate noise records exist for filtering checks
        assertThat(appointments)
                .anyMatch(a -> a.getStatus() == Appointment.AppointmentStatus.CANCELLED)
                .anyMatch(a -> a.getDescription().contains("Cataract Extraction"))
                .anyMatch(a -> a.getDescription().contains("Spine PT"))
                .anyMatch(a -> a.getDescription().contains("Annual physical"))
                .anyMatch(a -> a.getDescription().contains("Injection follow-up"));

        List<PractitionerRole> roles = resourcesOfType(bundle, PractitionerRole.class);
        assertThat(roles).hasSize(6);
        assertThat(roles)
                .allSatisfy(role ->
                        assertThat(role.getPractitioner().getReference()).startsWith("Practitioner/"));

        List<ServiceRequest> referrals = resourcesOfType(bundle, ServiceRequest.class);
        assertThat(referrals).hasSize(4);
        assertThat(referrals).allSatisfy(sr -> {
            assertThat(sr.getIntent()).isEqualTo(ServiceRequest.ServiceRequestIntent.ORDER);
            assertThat(sr.getSubject().getReference()).startsWith("Patient/");
        });
        assertThat(referrals).anyMatch(sr -> sr.getStatus() == ServiceRequest.ServiceRequestStatus.COMPLETED);
        assertThat(referrals).anyMatch(sr -> sr.getCode().getText().contains("Spine PT"));

        assertThat(resourcesOfType(bundle, MedicationRequest.class))
                .allSatisfy(r -> assertThat(r.getSubject().getReference()).startsWith("Patient/"));
        assertThat(resourcesOfType(bundle, DiagnosticReport.class))
                .allSatisfy(r -> assertThat(r.getSubject().getReference()).startsWith("Patient/"));
        assertThat(resourcesOfType(bundle, Observation.class))
                .allSatisfy(r -> assertThat(r.getSubject().getReference()).startsWith("Patient/"));
        assertThat(resourcesOfType(bundle, Procedure.class))
                .allSatisfy(r -> assertThat(r.getSubject().getReference()).startsWith("Patient/"));
    }

    private static <T extends Resource> List<T> resourcesOfType(Bundle bundle, Class<T> type) {
        return bundle.getEntry().stream()
                .map(Bundle.BundleEntryComponent::getResource)
                .filter(type::isInstance)
                .map(type::cast)
                .toList();
    }
}
