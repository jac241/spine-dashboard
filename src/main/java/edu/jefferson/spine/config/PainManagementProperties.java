package edu.jefferson.spine.config;

import edu.jefferson.spine.fhir.FhirVisitClassificationRules;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration properties governing read-only Pain Management scheduling fallback contact,
 * configurable Pain Management / PM&amp;R visit classification rules, spine pain procedure
 * classification rules, and spine pain medication classification rules with higher-precedence
 * exclusions.
 *
 * <p><strong>Data Provenance:</strong> Bound from application configuration
 * ({@code spine.outpatient.pain.*}) and environment variables. Contains clinic configuration only
 * — no patient PHI is stored here.
 *
 * @param schedulingPhone human-readable scheduling phone label fallback (defaults to
 *     {@code 1-800-JEFF-NOW})
 * @param schedulingPhoneHref dialable {@code tel:} digits matching {@code schedulingPhone}
 *     (defaults to {@code 18005333669})
 * @param classification OR-match inclusion lists, higher-precedence exclusions, and telehealth
 *     keywords used to classify FHIR Pain Management and PM&amp;R appointments and active referrals
 * @param procedures OR-match inclusion keywords and higher-precedence exclusion keywords used to
 *     classify FHIR {@code Procedure} records as spine pain injections or nerve blocks
 * @param medications OR-match inclusion keywords and higher-precedence exclusion keywords used to
 *     classify active {@code community}/{@code discharge} FHIR {@code MedicationRequest} records as
 *     spine pain medications including Schedule II opioids (never used to auto-compute
 *     anticoagulant holds)
 * @param suggestedClinics configurable static default clinics shown as {@code Suggested} fallback
 *     entries in client-side outside pain visit autocomplete (empty list disables static defaults)
 */
@ConfigurationProperties(prefix = "spine.outpatient.pain")
public record PainManagementProperties(
        @DefaultValue("1-800-JEFF-NOW") String schedulingPhone,
        @DefaultValue("18005333669") String schedulingPhoneHref,
        @DefaultValue Classification classification,
        @DefaultValue Procedures procedures,
        @DefaultValue Medications medications,

        @DefaultValue({
            "Rothman Orthopaedics — Pain Management",
            "Penn Pain Medicine — Tuttleman",
            "Jefferson Pain Center — Center City"
        })
        List<String> suggestedClinics) {

    public static final String DEFAULT_SCHEDULING_PHONE = "1-800-JEFF-NOW";
    public static final String DEFAULT_SCHEDULING_PHONE_HREF = "18005333669";
    public static final List<String> DEFAULT_SUGGESTED_CLINICS = List.of(
            "Rothman Orthopaedics — Pain Management",
            "Penn Pain Medicine — Tuttleman",
            "Jefferson Pain Center — Center City");

    /**
     * Compact constructor normalizing blank strings and null nested records to defaults.
     *
     * <p><strong>Preconditions:</strong> Blank values for {@code schedulingPhone} or
     * {@code schedulingPhoneHref} fall back to {@value #DEFAULT_SCHEDULING_PHONE} and
     * {@value #DEFAULT_SCHEDULING_PHONE_HREF} respectively. An empty {@code suggestedClinics} list
     * is preserved as empty so deployments can opt out of static defaults via environment variable.
     */
    @ConstructorBinding
    public PainManagementProperties {
        schedulingPhone = isBlank(schedulingPhone) ? DEFAULT_SCHEDULING_PHONE : schedulingPhone.trim();
        schedulingPhoneHref = isBlank(schedulingPhoneHref) ? DEFAULT_SCHEDULING_PHONE_HREF : schedulingPhoneHref.trim();
        classification = classification == null ? Classification.defaults() : classification;
        procedures = procedures == null ? Procedures.defaults() : procedures;
        medications = medications == null ? Medications.defaults() : medications;
        suggestedClinics = normalize(suggestedClinics);
    }

    /**
     * Convenience constructor defaulting {@code procedures}, {@code medications}, and
     * {@code suggestedClinics}.
     *
     * @param schedulingPhone human-readable scheduling phone label fallback
     * @param schedulingPhoneHref dialable {@code tel:} digits matching {@code schedulingPhone}
     * @param classification visit and referral classification rules
     */
    public PainManagementProperties(String schedulingPhone, String schedulingPhoneHref, Classification classification) {
        this(
                schedulingPhone,
                schedulingPhoneHref,
                classification,
                Procedures.defaults(),
                Medications.defaults(),
                DEFAULT_SUGGESTED_CLINICS);
    }

    /**
     * Convenience constructor defaulting {@code medications} and {@code suggestedClinics}.
     *
     * @param schedulingPhone human-readable scheduling phone label fallback
     * @param schedulingPhoneHref dialable {@code tel:} digits matching {@code schedulingPhone}
     * @param classification visit and referral classification rules
     * @param procedures spine pain procedure classification rules
     */
    public PainManagementProperties(
            String schedulingPhone, String schedulingPhoneHref, Classification classification, Procedures procedures) {
        this(
                schedulingPhone,
                schedulingPhoneHref,
                classification,
                procedures,
                Medications.defaults(),
                DEFAULT_SUGGESTED_CLINICS);
    }

    /**
     * Convenience constructor defaulting {@code suggestedClinics} to
     * {@link #DEFAULT_SUGGESTED_CLINICS}.
     *
     * @param schedulingPhone human-readable scheduling phone label fallback
     * @param schedulingPhoneHref dialable {@code tel:} digits matching {@code schedulingPhone}
     * @param classification visit and referral classification rules
     * @param procedures spine pain procedure classification rules
     * @param medications spine pain medication classification rules
     */
    public PainManagementProperties(
            String schedulingPhone,
            String schedulingPhoneHref,
            Classification classification,
            Procedures procedures,
            Medications medications) {
        this(schedulingPhone, schedulingPhoneHref, classification, procedures, medications, DEFAULT_SUGGESTED_CLINICS);
    }

    public static PainManagementProperties defaults() {
        return new PainManagementProperties(
                DEFAULT_SCHEDULING_PHONE,
                DEFAULT_SCHEDULING_PHONE_HREF,
                Classification.defaults(),
                Procedures.defaults(),
                Medications.defaults(),
                DEFAULT_SUGGESTED_CLINICS);
    }

    /**
     * Configurable OR-match inclusion lists, higher-precedence exclusion list, and telehealth
     * detection keywords for Pain Management and PM&amp;R visit and referral classification.
     *
     * <p><strong>Data Provenance:</strong> Bound from
     * {@code spine.outpatient.pain.classification.*}. Raw {@code "Anesthesiology"} is intentionally
     * omitted from default inclusions to prevent surgical anesthesia or Pre-Admission Testing false
     * positives; exclusions always take precedence over inclusions and exact ID overrides.
     *
     * @param departmentNames substring/boundary OR-match list against location/department display
     *     names and appointment descriptions
     * @param locationIds exact case-insensitive OR-match list against FHIR {@code Location.id}
     * @param specialties substring/boundary OR-match list against {@code PractitionerRole} and
     *     {@code Appointment.specialty}
     * @param serviceTypes substring/boundary OR-match list against {@code Appointment.serviceType}
     *     and {@code Appointment.appointmentType}
     * @param practitionerIds exact case-insensitive OR-match list against FHIR
     *     {@code Practitioner.id}
     * @param practitionerNames exact case-insensitive OR-match list against practitioner display
     *     names
     * @param referralKeywords substring/boundary OR-match list against {@code ServiceRequest} code,
     *     category, performer display text, and reason text
     * @param exclusions higher-precedence exclusion terms applied uniformly to Pain Management
     *     appointments and referrals (short tokens of length {@code <= 3} match on word
     *     boundaries)
     * @param telehealthKeywords keywords identifying video/telehealth visits on appointments or
     *     locations
     */
    public record Classification(
            @DefaultValue({
                "Pain Management",
                "Pain Center",
                "Pain Medicine",
                "Pain Clinic",
                "Interventional Pain",
                "Pain",
                "PM&R",
                "PMR",
                "Physical Medicine",
                "Physiatry"
            })
            List<String> departmentNames,

            @DefaultValue List<String> locationIds,

            @DefaultValue({
                "Pain Management",
                "Pain Medicine",
                "Interventional Pain",
                "Pain",
                "PM&R",
                "PMR",
                "Physical Medicine",
                "Physiatry"
            })
            List<String> specialties,

            @DefaultValue({
                "Pain Management",
                "Pain Medicine",
                "Interventional Pain",
                "Pain",
                "PM&R",
                "PMR",
                "Physical Medicine",
                "Physiatry"
            })
            List<String> serviceTypes,

            @DefaultValue List<String> practitionerIds,
            @DefaultValue List<String> practitionerNames,

            @DefaultValue({
                "Pain Management",
                "Pain Center",
                "Pain Medicine",
                "Pain Clinic",
                "Interventional Pain",
                "Pain",
                "PM&R",
                "PMR",
                "Physical Medicine",
                "Physiatry"
            })
            List<String> referralKeywords,

            @DefaultValue({
                "Physical Therapy",
                "PT",
                "Occupational Therapy",
                "OT",
                "Pre-Admission",
                "PAT",
                "Palliative",
                "Hospice",
                "Obstetric"
            })
            List<String> exclusions,

            @DefaultValue({"Telehealth", "Video", "Virtual", "Telemedicine"})
            List<String> telehealthKeywords) {

        /**
         * Compact constructor trimming each entry, discarding blanks, and producing immutable
         * lists safe for concurrent read access.
         */
        public Classification {
            departmentNames = normalize(departmentNames);
            locationIds = normalize(locationIds);
            specialties = normalize(specialties);
            serviceTypes = normalize(serviceTypes);
            practitionerIds = normalize(practitionerIds);
            practitionerNames = normalize(practitionerNames);
            referralKeywords = normalize(referralKeywords);
            exclusions = normalize(exclusions);
            telehealthKeywords = normalize(telehealthKeywords);
        }

        public FhirVisitClassificationRules toRules() {
            return FhirVisitClassificationRules.builder()
                    .departmentNames(departmentNames)
                    .locationIds(locationIds)
                    .specialties(specialties)
                    .serviceTypes(serviceTypes)
                    .practitionerIds(practitionerIds)
                    .practitionerNames(practitionerNames)
                    .referralKeywords(referralKeywords)
                    .exclusions(exclusions)
                    .telehealthKeywords(telehealthKeywords)
                    .build();
        }

        public static Classification defaults() {
            return new Classification(
                    List.of(
                            "Pain Management",
                            "Pain Center",
                            "Pain Medicine",
                            "Pain Clinic",
                            "Interventional Pain",
                            "Pain",
                            "PM&R",
                            "PMR",
                            "Physical Medicine",
                            "Physiatry"),
                    List.of(),
                    List.of(
                            "Pain Management",
                            "Pain Medicine",
                            "Interventional Pain",
                            "Pain",
                            "PM&R",
                            "PMR",
                            "Physical Medicine",
                            "Physiatry"),
                    List.of(
                            "Pain Management",
                            "Pain Medicine",
                            "Interventional Pain",
                            "Pain",
                            "PM&R",
                            "PMR",
                            "Physical Medicine",
                            "Physiatry"),
                    List.of(),
                    List.of(),
                    List.of(
                            "Pain Management",
                            "Pain Center",
                            "Pain Medicine",
                            "Pain Clinic",
                            "Interventional Pain",
                            "Pain",
                            "PM&R",
                            "PMR",
                            "Physical Medicine",
                            "Physiatry"),
                    List.of(
                            "Physical Therapy",
                            "PT",
                            "Occupational Therapy",
                            "OT",
                            "Pre-Admission",
                            "PAT",
                            "Palliative",
                            "Hospice",
                            "Obstetric"),
                    List.of("Telehealth", "Video", "Virtual", "Telemedicine"));
        }
    }

    /**
     * Configurable OR-match inclusion keywords and higher-precedence exclusions for classifying
     * FHIR R4 {@code Procedure} resources as spine pain procedures (epidural injections, nerve
     * blocks, ablations, discograms, and related interventions).
     *
     * <p><strong>Data Provenance:</strong> Bound from {@code spine.outpatient.pain.procedures.*}.
     * Contains clinic classification rules only — no patient PHI is stored here. Exclusions always
     * take precedence over inclusions; short tokens of length {@code <= 3} match on word
     * boundaries via {@code FhirTermMatcher}.
     *
     * @param keywords OR-match inclusion keywords evaluated against {@code Procedure.code} labels
     * @param exclusions higher-precedence exclusion keywords suppressing non-spine or non-pain
     *     procedures
     */
    public record Procedures(
            @DefaultValue({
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
                "Basivertebral Nerve Ablation"
            })
            List<String> keywords,

            @DefaultValue({
                "Colonoscopy",
                "Appendectomy",
                "Electrocardiogram",
                "ECG",
                "EKG",
                "Physical Therapy",
                "PT",
                "Cataract"
            })
            List<String> exclusions) {

        /**
         * Compact constructor trimming each entry, discarding blanks, and producing immutable
         * lists safe for concurrent read access.
         */
        public Procedures {
            keywords = normalize(keywords);
            exclusions = normalize(exclusions);
        }

        public static Procedures defaults() {
            return new Procedures(
                    List.of(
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
                            "Basivertebral Nerve Ablation"),
                    List.of(
                            "Colonoscopy",
                            "Appendectomy",
                            "Electrocardiogram",
                            "ECG",
                            "EKG",
                            "Physical Therapy",
                            "PT",
                            "Cataract"));
        }
    }

    /**
     * Configurable OR-match inclusion keywords and higher-precedence exclusions for classifying
     * active {@code community}/{@code discharge} FHIR R4 {@code MedicationRequest} resources as
     * spine pain pharmacotherapy.
     *
     * <p><strong>Data Provenance:</strong> Bound from {@code spine.outpatient.pain.medications.*}.
     * Contains clinic classification rules only — no patient PHI is stored here. Default
     * inclusions cover spine pain pharmacotherapy including Schedule II opioids for chronic spine
     * pain patients; exclusions (including {@code Aspirin}, anticoagulants, antiplatelets, and
     * unrelated maintenance medications) always take precedence over inclusions. Never used to
     * auto-compute pre-operative medication holds.
     *
     * @param keywords OR-match inclusion keywords evaluated against medication display and
     *     classification labels (49 generic and brand defaults, including Schedule II opioids)
     * @param exclusions higher-precedence exclusion keywords suppressing anticoagulants,
     *     antiplatelets, aspirin combinations, and unrelated maintenance medications (22 defaults)
     */
    public record Medications(
            @DefaultValue({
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
                "Oxymorphone"
            })
            List<String> keywords,

            @DefaultValue({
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
                "Cetirizine"
            })
            List<String> exclusions) {

        /**
         * Compact constructor trimming each entry, discarding blanks, and producing immutable
         * lists safe for concurrent read access.
         */
        public Medications {
            keywords = normalize(keywords);
            exclusions = normalize(exclusions);
        }

        public static Medications defaults() {
            return new Medications(
                    List.of(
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
                            "Oxymorphone"),
                    List.of(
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
                            "Cetirizine"));
        }
    }

    private static List<String> normalize(@Nullable List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream()
                .filter(v -> v != null && !v.isBlank())
                .map(String::trim)
                .toList();
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.isBlank();
    }
}
