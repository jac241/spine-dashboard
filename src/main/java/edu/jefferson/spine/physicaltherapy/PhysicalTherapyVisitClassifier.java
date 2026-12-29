package edu.jefferson.spine.physicaltherapy;

import edu.jefferson.spine.config.PhysicalTherapyProperties;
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
 * FHIR outpatient Physical Therapy appointments and active referrals by delegating to
 * {@link FhirVisitClassifier}.
 *
 * <p><strong>Data Provenance:</strong> Evaluates rules configured in
 * {@link PhysicalTherapyProperties} against transient DTOs returned by
 * {@code FhirOutpatientGateway}. Stores no patient data and executes no network or database calls.
 *
 * <p><strong>Matching Rules:</strong> Matches all outpatient Physical Therapy without requiring
 * {@code "Spine"}. Exclusions ({@code Occupational Therapy}, {@code OT}, {@code Physical Medicine},
 * {@code PM&R}, {@code PMR}, {@code Physiatry}) always take precedence over inclusions and exact ID
 * overrides. Configured with {@link FhirVisitClassifier.MatchOptions} {@code (true, true)} so
 * specialty matching includes {@code PractitionerRole.roles()} and service-type matching includes
 * {@code Appointment.appointmentType()}.
 */
@Component
public class PhysicalTherapyVisitClassifier {

    private static final FhirVisitClassifier.MatchOptions MATCH_OPTIONS =
            new FhirVisitClassifier.MatchOptions(true, true);

    private final FhirVisitClassifier delegate;

    public PhysicalTherapyVisitClassifier(PhysicalTherapyProperties physicalTherapyProperties) {
        this.delegate = new FhirVisitClassifier(
                physicalTherapyProperties.classification().toRules(), MATCH_OPTIONS);
    }

    public boolean isPhysicalTherapyAppointment(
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

    public boolean isPhysicalTherapyReferral(FhirReferralSummary referral) {
        return delegate.matchesReferral(referral);
    }

    public boolean matchesPhysicalTherapySpecialtyLabel(@Nullable String text) {
        return delegate.matchesSpecialtyLabel(text);
    }

    public boolean isTelehealthVisit(FhirAppointmentSummary appointment, @Nullable FhirLocationDetails location) {
        return delegate.isTelehealthVisit(appointment, location);
    }
}
