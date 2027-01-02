package edu.jefferson.spine.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/**
 * Unit tests verifying {@link PainManagementProperties} default binding, omission of raw
 * {@code Anesthesiology}, override binding, and normalization of blank or null values.
 */
class PainManagementPropertiesTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(TestConfig.class);

    @Test
    void bindsProductionDefaultsAndOmitsRawAnesthesiology() {
        contextRunner.run(context -> {
            PainManagementProperties props = context.getBean(PainManagementProperties.class);
            assertThat(props.schedulingPhone()).isEqualTo("1-800-JEFF-NOW");
            assertThat(props.schedulingPhoneHref()).isEqualTo("18005333669");
            assertThat(props.classification().departmentNames())
                    .containsExactly(
                            "Pain Management",
                            "Pain Center",
                            "Pain Medicine",
                            "Pain Clinic",
                            "Interventional Pain",
                            "Pain",
                            "PM&R",
                            "PMR",
                            "Physical Medicine",
                            "Physiatry");
            assertThat(props.classification().locationIds()).isEmpty();
            assertThat(props.classification().specialties())
                    .containsExactly(
                            "Pain Management",
                            "Pain Medicine",
                            "Interventional Pain",
                            "Pain",
                            "PM&R",
                            "PMR",
                            "Physical Medicine",
                            "Physiatry");
            assertThat(props.classification().serviceTypes())
                    .containsExactly(
                            "Pain Management",
                            "Pain Medicine",
                            "Interventional Pain",
                            "Pain",
                            "PM&R",
                            "PMR",
                            "Physical Medicine",
                            "Physiatry");
            assertThat(props.classification().practitionerIds()).isEmpty();
            assertThat(props.classification().practitionerNames()).isEmpty();
            assertThat(props.classification().referralKeywords())
                    .containsExactly(
                            "Pain Management",
                            "Pain Center",
                            "Pain Medicine",
                            "Pain Clinic",
                            "Interventional Pain",
                            "Pain",
                            "PM&R",
                            "PMR",
                            "Physical Medicine",
                            "Physiatry");
            assertThat(props.classification().exclusions())
                    .containsExactly(
                            "Physical Therapy",
                            "PT",
                            "Occupational Therapy",
                            "OT",
                            "Pre-Admission",
                            "PAT",
                            "Palliative",
                            "Hospice",
                            "Obstetric");
            assertThat(props.classification().telehealthKeywords())
                    .containsExactly("Telehealth", "Video", "Virtual", "Telemedicine");

            assertThat(props.classification().departmentNames()).doesNotContain("Anesthesiology");
            assertThat(props.classification().specialties()).doesNotContain("Anesthesiology");
            assertThat(props.classification().serviceTypes()).doesNotContain("Anesthesiology");
            assertThat(props.classification().referralKeywords()).doesNotContain("Anesthesiology");

            assertThat(props.procedures().keywords())
                    .containsExactly(
                            "Epidural",
                            "ESI",
                            "TFESI",
                            "Medial Branch Block",
                            "Radiofrequency Ablation",
                            "RFA",
                            "Facet",
                            "Trigger Point",
                            "Discogram",
                            "Nerve Block",
                            "Spine Injection",
                            "Caudal",
                            "Sacroiliac Injection",
                            "SI Joint Injection",
                            "Sacroiliac Joint Injection",
                            "Minimally Invasive Lumbar Decompression",
                            "MILD Procedure",
                            "Intracept",
                            "Basivertebral Nerve Ablation")
                    .doesNotContain("MILD");
            assertThat(props.procedures().exclusions())
                    .containsExactly(
                            "Colonoscopy",
                            "Appendectomy",
                            "Electrocardiogram",
                            "ECG",
                            "EKG",
                            "Physical Therapy",
                            "PT",
                            "Cataract");

            assertThat(props.medications().keywords())
                    .hasSize(49)
                    .containsExactly(
                            "Gabapentin",
                            "Neurontin",
                            "Pregabalin",
                            "Lyrica",
                            "Duloxetine",
                            "Cymbalta",
                            "Meloxicam",
                            "Mobic",
                            "Ibuprofen",
                            "Advil",
                            "Motrin",
                            "Naproxen",
                            "Aleve",
                            "Celecoxib",
                            "Celebrex",
                            "Diclofenac",
                            "Voltaren",
                            "Ketorolac",
                            "Toradol",
                            "Methylprednisolone",
                            "Medrol",
                            "Prednisone",
                            "Dexamethasone",
                            "Cyclobenzaprine",
                            "Flexeril",
                            "Tizanidine",
                            "Zanaflex",
                            "Methocarbamol",
                            "Robaxin",
                            "Baclofen",
                            "Acetaminophen",
                            "Tylenol",
                            "Tramadol",
                            "Lidocaine",
                            "Oxycodone",
                            "OxyContin",
                            "Percocet",
                            "Hydrocodone",
                            "Norco",
                            "Vicodin",
                            "Hydromorphone",
                            "Dilaudid",
                            "Morphine",
                            "MS Contin",
                            "Fentanyl",
                            "Methadone",
                            "Tapentadol",
                            "Nucynta",
                            "Oxymorphone");
            assertThat(props.medications().exclusions())
                    .hasSize(22)
                    .containsExactly(
                            "Apixaban",
                            "Eliquis",
                            "Warfarin",
                            "Coumadin",
                            "Rivaroxaban",
                            "Xarelto",
                            "Dabigatran",
                            "Pradaxa",
                            "Enoxaparin",
                            "Lovenox",
                            "Clopidogrel",
                            "Plavix",
                            "Ticagrelor",
                            "Brilinta",
                            "Prasugrel",
                            "Effient",
                            "Heparin",
                            "Aspirin",
                            "Atorvastatin",
                            "Lisinopril",
                            "Metformin",
                            "Cetirizine");
            assertThat(props.suggestedClinics())
                    .containsExactly(
                            "Rothman Orthopaedics — Pain Management",
                            "Penn Pain Medicine — Tuttleman",
                            "Jefferson Pain Center — Center City");
        });
    }

    @Test
    void bindsCustomOverridesAndNormalizesBlankValues() {
        contextRunner
                .withPropertyValues(
                        "spine.outpatient.pain.scheduling-phone=215-555-0188",
                        "spine.outpatient.pain.scheduling-phone-href=2155550188",
                        "spine.outpatient.pain.classification.location-ids=loc-pain-1, loc-pain-2",
                        "spine.outpatient.pain.classification.exclusions=PT,OT,PAT,Cardiology",
                        "spine.outpatient.pain.procedures.keywords=Epidural, Nerve Block",
                        "spine.outpatient.pain.procedures.exclusions=Colonoscopy, ECG",
                        "spine.outpatient.pain.medications.keywords=Gabapentin, Meloxicam",
                        "spine.outpatient.pain.medications.exclusions=Aspirin, Apixaban",
                        "spine.outpatient.pain.suggested-clinics=Custom Clinic A, Custom Clinic B")
                .run(context -> {
                    PainManagementProperties props = context.getBean(PainManagementProperties.class);
                    assertThat(props.schedulingPhone()).isEqualTo("215-555-0188");
                    assertThat(props.schedulingPhoneHref()).isEqualTo("2155550188");
                    assertThat(props.classification().locationIds()).containsExactly("loc-pain-1", "loc-pain-2");
                    assertThat(props.classification().exclusions()).containsExactly("PT", "OT", "PAT", "Cardiology");
                    assertThat(props.procedures().keywords()).containsExactly("Epidural", "Nerve Block");
                    assertThat(props.procedures().exclusions()).containsExactly("Colonoscopy", "ECG");
                    assertThat(props.medications().keywords()).containsExactly("Gabapentin", "Meloxicam");
                    assertThat(props.medications().exclusions()).containsExactly("Aspirin", "Apixaban");
                    assertThat(props.suggestedClinics()).containsExactly("Custom Clinic A", "Custom Clinic B");
                });

        contextRunner
                .withPropertyValues("spine.outpatient.pain.suggested-clinics=")
                .run(context -> {
                    PainManagementProperties props = context.getBean(PainManagementProperties.class);
                    assertThat(props.suggestedClinics()).isEmpty();
                });

        PainManagementProperties normalized = new PainManagementProperties(
                "   ",
                "",
                new PainManagementProperties.Classification(
                        List.of("  Pain Center  ", " "),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of("PAT", " "),
                        List.of()),
                new PainManagementProperties.Procedures(List.of("  RFA  ", " "), List.of("  ECG ", "")),
                new PainManagementProperties.Medications(List.of("  Mobic  ", " "), List.of("  Aspirin ", "")),
                List.of("  Rothman Pain  ", " "));
        assertThat(normalized.schedulingPhone()).isEqualTo("1-800-JEFF-NOW");
        assertThat(normalized.schedulingPhoneHref()).isEqualTo("18005333669");
        assertThat(normalized.classification().departmentNames()).containsExactly("Pain Center");
        assertThat(normalized.classification().exclusions()).containsExactly("PAT");
        assertThat(normalized.procedures().keywords()).containsExactly("RFA");
        assertThat(normalized.procedures().exclusions()).containsExactly("ECG");
        assertThat(normalized.medications().keywords()).containsExactly("Mobic");
        assertThat(normalized.medications().exclusions()).containsExactly("Aspirin");
        assertThat(normalized.suggestedClinics()).containsExactly("Rothman Pain");

        PainManagementProperties threeArg = new PainManagementProperties(
                "215-555-0199", "2155550199", PainManagementProperties.Classification.defaults());
        assertThat(threeArg.procedures()).isEqualTo(PainManagementProperties.Procedures.defaults());
        assertThat(threeArg.medications()).isEqualTo(PainManagementProperties.Medications.defaults());
        assertThat(threeArg.suggestedClinics()).isEqualTo(PainManagementProperties.DEFAULT_SUGGESTED_CLINICS);

        PainManagementProperties fourArg = new PainManagementProperties(
                "215-555-0199",
                "2155550199",
                PainManagementProperties.Classification.defaults(),
                PainManagementProperties.Procedures.defaults());
        assertThat(fourArg.medications()).isEqualTo(PainManagementProperties.Medications.defaults());
        assertThat(fourArg.suggestedClinics()).isEqualTo(PainManagementProperties.DEFAULT_SUGGESTED_CLINICS);

        PainManagementProperties fiveArg = new PainManagementProperties(
                "215-555-0199",
                "2155550199",
                PainManagementProperties.Classification.defaults(),
                PainManagementProperties.Procedures.defaults(),
                PainManagementProperties.Medications.defaults());
        assertThat(fiveArg.suggestedClinics()).isEqualTo(PainManagementProperties.DEFAULT_SUGGESTED_CLINICS);
    }

    @Configuration
    @EnableConfigurationProperties(PainManagementProperties.class)
    static class TestConfig {}
}
