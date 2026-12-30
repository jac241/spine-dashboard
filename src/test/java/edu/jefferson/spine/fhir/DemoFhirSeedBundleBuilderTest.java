package edu.jefferson.spine.fhir;

import static org.assertj.core.api.Assertions.assertThat;

import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.config.PhysicalTherapyProperties;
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
 * {@link Clock}-relative, HAPI JPA-searchable R4 transaction bundle covering all 10 read-only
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
                        DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID,
                        DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID);
        assertThat(patients)
                .extracting(p -> p.getIdentifierFirstRep().getValue())
                .doesNotHaveDuplicates()
                .containsExactlyInAnyOrder(
                        DemoPersonaFixtures.MOCK_PATIENT_MRN,
                        DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_MRN,
                        DemoPersonaFixtures.MOCK_SURGERY_PATIENT_MRN,
                        DemoPersonaFixtures.MOCK_NO_PT_PATIENT_MRN);

        List<Appointment> appointments = resourcesOfType(bundle, Appointment.class);
        assertThat(appointments).hasSize(28);
        for (Appointment appt : appointments) {
            assertThat(appt.getParticipant())
                    .anyMatch(p -> p.getActor().getReference().startsWith("Patient/"));
            assertThat(appt.getServiceCategory())
                    .anyMatch(cc -> cc.getCoding().stream()
                            .anyMatch(
                                    c -> "http://terminology.hl7.org/CodeSystem/service-category".equals(c.getSystem())
                                            && ("appointment".equals(c.getCode()) || "surgery".equals(c.getCode()))));
            if (appt.getStatus() == Appointment.AppointmentStatus.FULFILLED) {
                assertThat(appt.getStart().toInstant())
                        .isBefore(FIXED_CLOCK.instant())
                        .isAfter(FIXED_CLOCK.instant().minus(java.time.Duration.ofDays(90)));
            } else {
                assertThat(appt.getStart().toInstant()).isAfter(FIXED_CLOCK.instant());
            }
        }

        // Verify Elena's 2 upcoming + 12 fulfilled PT visits
        List<Appointment> elenaUpcomingPt = appointments.stream()
                .filter(a -> hasPatient(a, DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .filter(a -> a.getStatus() == Appointment.AppointmentStatus.BOOKED)
                .filter(a -> a.getIdElement().getIdPart().startsWith("mock-appt-elena-pt"))
                .toList();
        assertThat(elenaUpcomingPt).hasSize(2);
        List<Appointment> elenaCompletedPt = appointments.stream()
                .filter(a -> hasPatient(a, DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID))
                .filter(a -> a.getStatus() == Appointment.AppointmentStatus.FULFILLED)
                .toList();
        assertThat(elenaCompletedPt).hasSize(12);

        // Verify Jordan has 0 PT appointments, Robert has 1 upcoming and 0 completed PT
        assertThat(appointments.stream()
                        .filter(a -> hasPatient(a, DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID))
                        .filter(a -> a.getIdElement().getIdPart().contains("-pt")))
                .isEmpty();
        assertThat(appointments.stream()
                        .filter(a -> hasPatient(a, DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID))
                        .filter(a -> a.getIdElement().getIdPart().contains("-pt"))
                        .filter(a -> a.getStatus() == Appointment.AppointmentStatus.BOOKED))
                .hasSize(1);
        assertThat(appointments.stream()
                        .filter(a -> hasPatient(a, DemoPersonaFixtures.MOCK_SURGERY_PATIENT_FHIR_ID))
                        .filter(a -> a.getStatus() == Appointment.AppointmentStatus.FULFILLED))
                .isEmpty();

        // Verify Maya Brooks has 1 spine visit, 1 PCP visit, 0 PT appointments, 0 PT referrals
        List<Appointment> mayaAppointments = appointments.stream()
                .filter(a -> hasPatient(a, DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID))
                .toList();
        assertThat(mayaAppointments)
                .extracting(a -> a.getIdElement().getIdPart())
                .containsExactlyInAnyOrder("mock-appt-maya-md", "mock-appt-maya-pcp");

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
        assertThat(referrals).hasSize(6);
        assertThat(referrals).allSatisfy(sr -> {
            assertThat(sr.getIntent()).isEqualTo(ServiceRequest.ServiceRequestIntent.ORDER);
            assertThat(sr.getSubject().getReference()).startsWith("Patient/");
        });
        assertThat(referrals)
                .noneMatch(sr -> sr.getSubject()
                        .getReference()
                        .equals("Patient/" + DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID));
        assertThat(referrals).anyMatch(sr -> sr.getStatus() == ServiceRequest.ServiceRequestStatus.COMPLETED);
        assertThat(referrals).anyMatch(sr -> sr.getCode().getText().contains("Spine PT"));

        FhirVisitClassifier spineClassifier = new FhirVisitClassifier(
                OutpatientProperties.defaults().classification().toRules(),
                new FhirVisitClassifier.MatchOptions(false, false));
        FhirVisitClassifier ptClassifier = new FhirVisitClassifier(
                PhysicalTherapyProperties.defaults().classification().toRules(),
                new FhirVisitClassifier.MatchOptions(true, true));
        FhirVisitClassifier painClassifier = new FhirVisitClassifier(
                PainManagementProperties.defaults().classification().toRules(),
                new FhirVisitClassifier.MatchOptions(true, true));

        List<ServiceRequest> jordanPainReferrals = referrals.stream()
                .filter(sr -> sr.getIdElement().getIdPart().startsWith("mock-ref-jordan-pain-"))
                .toList();
        assertThat(jordanPainReferrals)
                .extracting(sr -> sr.getIdElement().getIdPart())
                .containsExactlyInAnyOrder("mock-ref-jordan-pain-active", "mock-ref-jordan-pain-completed");
        for (ServiceRequest sr : jordanPainReferrals) {
            assertThat(sr.getSubject().getReference())
                    .isEqualTo("Patient/" + DemoPersonaFixtures.MOCK_UNSCHEDULED_PATIENT_FHIR_ID);
            ServiceRequest.ServiceRequestStatus expectedStatus =
                    sr.getIdElement().getIdPart().equals("mock-ref-jordan-pain-active")
                            ? ServiceRequest.ServiceRequestStatus.ACTIVE
                            : ServiceRequest.ServiceRequestStatus.COMPLETED;
            assertThat(sr.getStatus()).isEqualTo(expectedStatus);
            assertThat(sr.getPerformerFirstRep().getDisplay()).isEqualTo("Jefferson Pain Center");

            FhirReferralSummary summary = new FhirReferralSummary(
                    sr.getIdElement().getIdPart(),
                    sr.getStatus().toCode(),
                    sr.getAuthoredOn().toInstant(),
                    sr.getRequester().getDisplay(),
                    sr.getCategory().stream().map(cc -> cc.getText()).toList(),
                    List.of(sr.getCode().getText()),
                    sr.getPerformer().stream().map(ref -> ref.getDisplay()).toList(),
                    sr.getReasonCodeFirstRep().getText());
            assertThat(painClassifier.matchesReferral(summary)).isTrue();
            assertThat(spineClassifier.matchesReferral(summary)).isFalse();
            assertThat(ptClassifier.matchesReferral(summary)).isFalse();
        }

        List<MedicationRequest> medications = resourcesOfType(bundle, MedicationRequest.class);
        assertThat(medications).allSatisfy(r -> {
            assertThat(r.getSubject().getReference()).startsWith("Patient/");
            assertThat(r.getCategory())
                    .anyMatch(cc -> cc.getCoding().stream()
                            .anyMatch(c -> "http://terminology.hl7.org/CodeSystem/medicationrequest-category"
                                            .equals(c.getSystem())
                                    && "community".equals(c.getCode())));
        });

        List<MedicationRequest> elenaMeds = medications.stream()
                .filter(m -> ("Patient/" + DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID)
                        .equals(m.getSubject().getReference()))
                .toList();
        assertThat(elenaMeds)
                .extracting(m -> m.getIdElement().getIdPart())
                .containsExactlyInAnyOrder(
                        "mock-med-elena-gabapentin",
                        "mock-med-elena-meloxicam",
                        "mock-med-elena-methylprednisolone",
                        "mock-med-elena-cyclobenzaprine",
                        "mock-med-elena-apixaban",
                        "mock-med-elena-atorvastatin");
        MedicationRequest gabapentin = elenaMeds.stream()
                .filter(m -> "mock-med-elena-gabapentin".equals(m.getIdElement().getIdPart()))
                .findFirst()
                .orElseThrow();
        MedicationRequest meloxicam = elenaMeds.stream()
                .filter(m -> "mock-med-elena-meloxicam".equals(m.getIdElement().getIdPart()))
                .findFirst()
                .orElseThrow();
        MedicationRequest methylpred = elenaMeds.stream()
                .filter(m -> "mock-med-elena-methylprednisolone"
                        .equals(m.getIdElement().getIdPart()))
                .findFirst()
                .orElseThrow();
        MedicationRequest cyclobenzaprine = elenaMeds.stream()
                .filter(m ->
                        "mock-med-elena-cyclobenzaprine".equals(m.getIdElement().getIdPart()))
                .findFirst()
                .orElseThrow();
        assertThat(gabapentin.getStatus()).isEqualTo(MedicationRequest.MedicationRequestStatus.ACTIVE);
        assertThat(meloxicam.getStatus()).isEqualTo(MedicationRequest.MedicationRequestStatus.ACTIVE);
        assertThat(methylpred.getStatus()).isEqualTo(MedicationRequest.MedicationRequestStatus.COMPLETED);
        assertThat(cyclobenzaprine.getStatus()).isEqualTo(MedicationRequest.MedicationRequestStatus.STOPPED);
        assertThat(gabapentin.getAuthoredOn().toInstant())
                .isBefore(FIXED_CLOCK.instant())
                .isAfter(meloxicam.getAuthoredOn().toInstant());
        assertThat(gabapentin.getDosageInstructionFirstRep().getPatientInstruction())
                .isNotBlank();
        assertThat(gabapentin.getRequester().getDisplay()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(meloxicam.getDosageInstructionFirstRep().getPatientInstruction())
                .isNotBlank();
        assertThat(meloxicam.getRequester().getDisplay()).isEqualTo("Dr. Priya Nair, MD");

        List<MedicationRequest> mayaMeds = medications.stream()
                .filter(m -> ("Patient/" + DemoPersonaFixtures.MOCK_NO_PT_PATIENT_FHIR_ID)
                        .equals(m.getSubject().getReference()))
                .toList();
        assertThat(mayaMeds)
                .extracting(m -> m.getIdElement().getIdPart())
                .containsExactlyInAnyOrder("mock-med-maya-vitamind", "mock-med-maya-cetirizine")
                .doesNotContain("mock-med-maya-ibuprofen");
        assertThat(mayaMeds)
                .extracting(m -> m.getMedicationCodeableConcept().getText())
                .contains("Vitamin D3 1000 IU oral capsule");
        assertThat(resourcesOfType(bundle, DiagnosticReport.class))
                .allSatisfy(r -> assertThat(r.getSubject().getReference()).startsWith("Patient/"));
        assertThat(resourcesOfType(bundle, Observation.class))
                .allSatisfy(r -> assertThat(r.getSubject().getReference()).startsWith("Patient/"));
        List<Procedure> procedures = resourcesOfType(bundle, Procedure.class);
        assertThat(procedures)
                .allSatisfy(r -> assertThat(r.getSubject().getReference()).startsWith("Patient/"));

        List<Procedure> elenaProcedures = procedures.stream()
                .filter(p -> ("Patient/" + DemoPersonaFixtures.MOCK_PATIENT_FHIR_ID)
                        .equals(p.getSubject().getReference()))
                .toList();
        assertThat(elenaProcedures)
                .extracting(p -> p.getIdElement().getIdPart())
                .containsExactlyInAnyOrder("mock-proc-elena-mbb", "mock-proc-elena-esi", "mock-proc-elena-colonoscopy");

        Procedure mbb = elenaProcedures.stream()
                .filter(p -> "mock-proc-elena-mbb".equals(p.getIdElement().getIdPart()))
                .findFirst()
                .orElseThrow();
        assertThat(mbb.getStatus()).isEqualTo(Procedure.ProcedureStatus.COMPLETED);
        assertThat(mbb.getCode().getText()).isEqualTo("Diagnostic L4\u2013L5 Medial Branch Block");
        assertThat(mbb.getPerformerFirstRep().getActor().getReference())
                .isEqualTo("Practitioner/" + DemoPersonaFixtures.PRAC_NAIR_ID);
        assertThat(mbb.getPerformerFirstRep().getActor().getDisplay()).isEqualTo("Dr. Priya Nair, MD");
        assertThat(mbb.getLocation().getReference()).isEqualTo("Location/" + DemoPersonaFixtures.LOC_PAIN_ID);
        assertThat(mbb.getLocation().getDisplay()).isEqualTo("Jefferson Pain Center");

        assertThat(procedures)
                .extracting(p -> p.getIdElement().getIdPart())
                .contains(
                        "mock-proc-elena-colonoscopy",
                        "mock-proc-jordan-pt-eval",
                        "mock-proc-robert-discogram",
                        "mock-proc-robert-appendectomy",
                        "mock-proc-maya-ecg");
    }

    private static boolean hasPatient(Appointment appt, String patientId) {
        String expected = "Patient/" + patientId;
        return appt.getParticipant().stream()
                .anyMatch(p -> expected.equals(p.getActor().getReference()));
    }

    private static <T extends Resource> List<T> resourcesOfType(Bundle bundle, Class<T> type) {
        return bundle.getEntry().stream()
                .map(Bundle.BundleEntryComponent::getResource)
                .filter(type::isInstance)
                .map(type::cast)
                .toList();
    }
}
