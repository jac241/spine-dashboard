package edu.jefferson.spine.fhir;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Immutable lookup directory mapping FHIR {@code Practitioner.id} values to their fetched
 * {@code Practitioner} and {@code PractitionerRole} details for a single request pipeline.
 *
 * <p><strong>Data Provenance:</strong> Populated in-memory per request by
 * {@link FhirAppointmentLoader#fetchPractitioners(java.util.Collection, FhirCallContext)} from live
 * Epic FHIR R4 or the loopback HAPI FHIR R4 demo server. Never persisted locally in PostgreSQL.
 *
 * @param practitionersById immutable map of FHIR {@code Practitioner.id} to practitioner details
 *     (entries returning HTTP {@code 404} are omitted)
 * @param rolesById immutable map of FHIR {@code Practitioner.id} to associated
 *     {@code PractitionerRole} summaries
 */
public record PractitionerDirectory(
        Map<String, FhirPractitionerDetails> practitionersById,
        Map<String, List<FhirPractitionerRoleDetails>> rolesById) {

    /**
     * Copies both maps defensively so directory instances remain immutable after construction.
     */
    public PractitionerDirectory {
        practitionersById = Map.copyOf(practitionersById);
        rolesById = Map.copyOf(rolesById);
    }

    /**
     * Returns an empty {@link PractitionerDirectory} when no appointments reference a practitioner.
     *
     * @return immutable empty directory
     */
    public static PractitionerDirectory empty() {
        return new PractitionerDirectory(Map.of(), Map.of());
    }

    /**
     * Returns the fetched {@link FhirPractitionerDetails} for an appointment's practitioner ID, or
     * {@code null} when the appointment has no practitioner ID or the lookup returned {@code 404}.
     *
     * @param appointment appointment summary to look up
     * @return matching practitioner details, or {@code null} if absent
     */
    public @Nullable FhirPractitionerDetails practitionerFor(FhirAppointmentSummary appointment) {
        String id = appointment.practitionerId();
        return id != null ? practitionersById.get(id) : null;
    }

    /**
     * Returns the fetched {@link FhirPractitionerRoleDetails} list for an appointment's
     * practitioner ID, or an empty list when absent.
     *
     * @param appointment appointment summary to look up
     * @return matching practitioner roles, or an empty immutable list if absent
     */
    public List<FhirPractitionerRoleDetails> rolesFor(FhirAppointmentSummary appointment) {
        String id = appointment.practitionerId();
        return id != null ? rolesById.getOrDefault(id, List.of()) : List.of();
    }
}
