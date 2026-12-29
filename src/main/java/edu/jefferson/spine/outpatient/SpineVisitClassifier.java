package edu.jefferson.spine.outpatient;

import edu.jefferson.spine.config.OutpatientProperties;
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
 * FHIR clinic appointments, scheduled surgeries, and active referrals by delegating to
 * {@link FhirVisitClassifier}.
 *
 * <p><strong>Data Provenance:</strong> Evaluates rules configured in {@link OutpatientProperties}
 * against transient DTOs returned by {@code FhirOutpatientGateway}. Stores no patient data.
 *
 * <p><strong>Matching Rules:</strong> Exclusions always take precedence over inclusions across all
 * three item types so Physical Therapy, PT, Occupational Therapy, Pain Management, Pain Center,
 * Anesthesiology, PM&amp;R, PMR, Physical Medicine, and Physiatry items never appear as Spine
 * Visits or spine surgeries. Configured with {@link FhirVisitClassifier.MatchOptions}
 * {@code (false, false)} so specialty matching checks {@code PractitionerRole.specialties()} only
 * and service-type matching checks {@code Appointment.serviceTypes()} only.
 */
@Component
public class SpineVisitClassifier {

    private static final FhirVisitClassifier.MatchOptions MATCH_OPTIONS =
            new FhirVisitClassifier.MatchOptions(false, false);

    private final FhirVisitClassifier delegate;

    public SpineVisitClassifier(OutpatientProperties outpatientProperties) {
        this.delegate =
                new FhirVisitClassifier(outpatientProperties.classification().toRules(), MATCH_OPTIONS);
    }

    public boolean isSpineAppointment(
            FhirAppointmentSummary appointment,
            @Nullable FhirPractitionerDetails practitioner,
            List<FhirPractitionerRoleDetails> roles,
            @Nullable FhirLocationDetails location) {
        return delegate.matchesAppointment(appointment, practitioner, roles, location);
    }

    public boolean isExcludedAppointment(
            FhirAppointmentSummary appointment,
            List<FhirPractitionerRoleDetails> roles,
            @Nullable FhirLocationDetails location) {
        return delegate.isExcludedAppointment(appointment, roles, location);
    }

    public boolean isSpineReferral(FhirReferralSummary referral) {
        return delegate.matchesReferral(referral);
    }

    public boolean matchesSpineSpecialtyLabel(@Nullable String text) {
        return delegate.matchesSpecialtyLabel(text);
    }

    public boolean isTelehealthVisit(FhirAppointmentSummary appointment, @Nullable FhirLocationDetails location) {
        return delegate.isTelehealthVisit(appointment, location);
    }

    FhirVisitClassifier delegate() {
        return delegate;
    }
}
