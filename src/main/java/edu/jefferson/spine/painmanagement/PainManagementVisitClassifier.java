package edu.jefferson.spine.painmanagement;

import edu.jefferson.spine.config.PainManagementProperties;
import edu.jefferson.spine.fhir.FhirAppointmentSummary;
import edu.jefferson.spine.fhir.FhirLocationDetails;
import edu.jefferson.spine.fhir.FhirPractitionerDetails;
import edu.jefferson.spine.fhir.FhirPractitionerRoleDetails;
import edu.jefferson.spine.fhir.FhirReferralSummary;
import edu.jefferson.spine.fhir.FhirVisitClassifier;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Evaluates configurable OR-match inclusion lists and higher-precedence exclusion rules across
 * FHIR Pain Management and PM&amp;R appointments and active referrals by delegating to
 * {@link FhirVisitClassifier}.
 *
 * <p><strong>Data Provenance:</strong> Evaluates rules configured in
 * {@link PainManagementProperties} against transient DTOs returned by
 * {@code FhirOutpatientGateway}. Stores no patient data and executes no network or database calls.
 *
 * <p><strong>Matching Rules:</strong> Raw {@code "Anesthesiology"} is omitted from default
 * inclusions to avoid surgical anesthesia or Pre-Admission Testing false positives.
 * Higher-precedence exclusions ({@code Physical Therapy}, {@code PT}, {@code Occupational Therapy},
 * {@code OT}, {@code Pre-Admission}, {@code PAT}, {@code Palliative}, {@code Hospice},
 * {@code Obstetric}) always override inclusions and exact ID overrides. Configured with
 * {@link FhirVisitClassifier.MatchOptions} {@code (true, true, true, true)} so specialty matching
 * includes {@code PractitionerRole.roles()}, service-type matching includes
 * {@code Appointment.appointmentType()}, explicit non-generic specialty terms in
 * {@code Appointment.reasonCode} (excluding bare {@code "Pain"}) route PM&amp;R/Pain visits that
 * Spine excludes, practitioner credential tokens trigger therapy exclusions, and configured
 * {@code practitionerNames} overrides match exactly (case-insensitive).
 */
@Component
public class PainManagementVisitClassifier {

    private static final FhirVisitClassifier.MatchOptions MATCH_OPTIONS =
            new FhirVisitClassifier.MatchOptions(true, true, true, true);

    private final FhirVisitClassifier delegate;

    public PainManagementVisitClassifier(PainManagementProperties painManagementProperties) {
        this.delegate = new FhirVisitClassifier(
                painManagementProperties.classification().toRules(), MATCH_OPTIONS);
    }

    /**
     * Returns whether an appointment matches Pain Management / PM&amp;R inclusion rules without
     * triggering any higher-precedence exclusion rule.
     *
     * @param appointment transient FHIR {@code Appointment} summary
     * @param practitioner optional enriched {@code Practitioner} details
     * @param roles enriched {@code PractitionerRole} entries for the appointment's practitioner
     * @param location optional enriched {@code Location} details
     * @return {@code true} if classified as a Pain Management visit
     */
    boolean isPainManagementAppointment(
            FhirAppointmentSummary appointment,
            @Nullable FhirPractitionerDetails practitioner,
            List<FhirPractitionerRoleDetails> roles,
            @Nullable FhirLocationDetails location) {
        return delegate.matchesAppointment(appointment, practitioner, roles, location);
    }

    /**
     * Returns whether an appointment matches any higher-precedence Pain Management exclusion term,
     * including structured practitioner qualifications and post-comma credential tokens.
     *
     * @param appointment transient FHIR {@code Appointment} summary
     * @param practitioner optional enriched {@code Practitioner} details
     * @param roles enriched {@code PractitionerRole} entries
     * @param location optional enriched {@code Location} details
     * @return {@code true} if excluded
     */
    boolean isExcludedAppointment(
            FhirAppointmentSummary appointment,
            @Nullable FhirPractitionerDetails practitioner,
            List<FhirPractitionerRoleDetails> roles,
            @Nullable FhirLocationDetails location) {
        return delegate.isExcludedAppointment(appointment, practitioner, roles, location);
    }

    /**
     * Returns whether an active {@code ServiceRequest} referral matches Pain Management / PM&amp;R
     * referral keywords without hitting any higher-precedence exclusion rule.
     *
     * @param referral transient FHIR {@code ServiceRequest} summary
     * @return {@code true} if classified as a Pain Management referral
     */
    boolean isPainManagementReferral(FhirReferralSummary referral) {
        return delegate.matchesReferral(referral);
    }

    /**
     * Returns whether a single specialty or role string matches Pain Management / PM&amp;R display
     * keywords.
     *
     * @param text specialty or role label, or {@code null}
     * @return {@code true} when matched
     */
    boolean matchesPainManagementSpecialtyLabel(@Nullable String text) {
        return delegate.matchesSpecialtyLabel(text);
    }

    /**
     * Returns whether structured FHIR flags or configured telehealth keywords identify a
     * video/telehealth visit.
     *
     * @param appointment transient FHIR {@code Appointment} summary
     * @param location optional enriched {@code Location} details
     * @return {@code true} when telehealth is detected
     */
    boolean isTelehealthVisit(FhirAppointmentSummary appointment, @Nullable FhirLocationDetails location) {
        return delegate.isTelehealthVisit(appointment, location);
    }

    FhirVisitClassifier delegate() {
        return delegate;
    }
}
