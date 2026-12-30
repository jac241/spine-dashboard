package edu.jefferson.spine.support;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;

import ca.uhn.fhir.context.FhirContext;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;
import org.hl7.fhir.r4.model.Address;
import org.hl7.fhir.r4.model.Appointment;
import org.hl7.fhir.r4.model.BooleanType;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.ContactPoint;
import org.hl7.fhir.r4.model.DateTimeType;
import org.hl7.fhir.r4.model.Dosage;
import org.hl7.fhir.r4.model.HumanName;
import org.hl7.fhir.r4.model.Location;
import org.hl7.fhir.r4.model.MedicationRequest;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.PractitionerRole;
import org.hl7.fhir.r4.model.Procedure;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.jspecify.annotations.Nullable;

/**
 * Shared WireMock FHIR R4 resource builder and stubbing utilities for Spring integration tests
 * running against {@link AbstractWebIntegrationTest#WIRE_MOCK}.
 */
public final class FhirWireMockStubs {

    public static final String EPIC_BASE = "/epic/FHIR/R4";
    public static final String DEMO_BASE = "/demo/FHIR/R4";

    private static final FhirContext FHIR_CONTEXT = FhirContext.forR4();

    private FhirWireMockStubs() {}

    public static String toJson(Resource resource) {
        return FHIR_CONTEXT.newJsonParser().encodeResourceToString(resource);
    }

    public static String bundleJson(Resource... resources) {
        return bundleJson(List.of(resources));
    }

    public static String bundleJson(List<? extends Resource> resources) {
        Bundle bundle = new Bundle();
        bundle.setType(Bundle.BundleType.SEARCHSET);
        for (Resource resource : resources) {
            Bundle.BundleEntryComponent entry = bundle.addEntry();
            entry.setResource(resource);
            entry.getSearch().setMode(Bundle.SearchEntryMode.MATCH);
        }
        return toJson(bundle);
    }

    /**
     * Builds a raw FHIR {@code searchset} bundle JSON string from raw entry resource JSON strings
     * for non-strict Epic payload edge cases (for example, omitted status or text-only categories).
     */
    public static String rawBundleJson(String... rawEntryResourceJsons) {
        String entries = List.of(rawEntryResourceJsons).stream()
                .map(resourceJson -> "{\"search\":{\"mode\":\"match\"},\"resource\":" + resourceJson + "}")
                .collect(Collectors.joining(","));
        return "{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[" + entries + "]}";
    }

    public static ResponseDefinitionBuilder fhirOk(String json) {
        return aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/fhir+json")
                .withBody(json);
    }

    public static ResponseDefinitionBuilder fhirOk(Resource resource) {
        return fhirOk(toJson(resource));
    }

    public static ResponseDefinitionBuilder fhirStatus(int status) {
        return aResponse()
                .withStatus(status)
                .withHeader("Content-Type", "application/fhir+json")
                .withBody("{\"resourceType\":\"OperationOutcome\",\"issue\":[{\"severity\":\"error\"}]}");
    }

    /**
     * Registers low-priority ({@code 10}) default responses for enrichment and fallback endpoints
     * ({@code 404} on single-resource {@code Practitioner}/{@code Location} reads, empty bundles on
     * {@code PractitionerRole} and {@code ServiceRequest}) so specific test stubs override them
     * cleanly without boilerplate.
     */
    public static void stubEmptyEnrichmentDefaults(WireMockServer server, String basePath) {
        server.stubFor(get(urlPathMatching(basePath + "/Practitioner/[^/]+"))
                .atPriority(10)
                .willReturn(fhirStatus(404)));
        server.stubFor(get(urlPathEqualTo(basePath + "/PractitionerRole"))
                .atPriority(10)
                .willReturn(fhirOk(bundleJson())));
        server.stubFor(get(urlPathMatching(basePath + "/Location/[^/]+"))
                .atPriority(10)
                .willReturn(fhirStatus(404)));
        server.stubFor(
                get(urlPathEqualTo(basePath + "/ServiceRequest")).atPriority(10).willReturn(fhirOk(bundleJson())));
    }

    public static void stubAppointments(
            WireMockServer server,
            String basePath,
            String fhirPatientId,
            String serviceCategory,
            List<Appointment> appointments) {
        server.stubFor(get(urlPathEqualTo(basePath + "/Appointment"))
                .withQueryParam("patient", equalTo(fhirPatientId))
                .withQueryParam("service-category", equalTo(serviceCategory))
                .willReturn(fhirOk(bundleJson(appointments))));
    }

    public static void stubPractitioner(WireMockServer server, String basePath, Practitioner practitioner) {
        String id = practitioner.getIdElement().getIdPart();
        server.stubFor(get(urlPathEqualTo(basePath + "/Practitioner/" + id)).willReturn(fhirOk(practitioner)));
    }

    public static void stubPractitionerNotFound(WireMockServer server, String basePath, String practitionerId) {
        server.stubFor(get(urlPathEqualTo(basePath + "/Practitioner/" + practitionerId))
                .willReturn(fhirStatus(404)));
    }

    public static void stubPractitionerRoles(
            WireMockServer server, String basePath, String practitionerId, List<PractitionerRole> roles) {
        server.stubFor(get(urlPathEqualTo(basePath + "/PractitionerRole"))
                .withQueryParam("practitioner", equalTo(practitionerId))
                .willReturn(fhirOk(bundleJson(roles))));
    }

    public static void stubLocation(WireMockServer server, String basePath, Location location) {
        String id = location.getIdElement().getIdPart();
        server.stubFor(get(urlPathEqualTo(basePath + "/Location/" + id)).willReturn(fhirOk(location)));
    }

    public static void stubLocationNotFound(WireMockServer server, String basePath, String locationId) {
        server.stubFor(get(urlPathEqualTo(basePath + "/Location/" + locationId)).willReturn(fhirStatus(404)));
    }

    public static void stubReferrals(
            WireMockServer server, String basePath, String fhirPatientId, List<ServiceRequest> referrals) {
        server.stubFor(get(urlPathEqualTo(basePath + "/ServiceRequest"))
                .withQueryParam("patient", equalTo(fhirPatientId))
                .withQueryParam("status", equalTo("active"))
                .willReturn(fhirOk(bundleJson(referrals))));
    }

    public static void stubProcedures(
            WireMockServer server, String basePath, String fhirPatientId, List<Procedure> procedures) {
        server.stubFor(get(urlPathEqualTo(basePath + "/Procedure"))
                .withQueryParam("patient", equalTo(fhirPatientId))
                .willReturn(fhirOk(bundleJson(procedures))));
    }

    public static void stubMedications(
            WireMockServer server, String basePath, String fhirPatientId, List<MedicationRequest> medications) {
        server.stubFor(get(urlPathEqualTo(basePath + "/MedicationRequest"))
                .withQueryParam("patient", equalTo(fhirPatientId))
                .willReturn(fhirOk(bundleJson(medications))));
    }

    public static Appointment appointment(
            String id,
            String status,
            Instant start,
            @Nullable Instant end,
            @Nullable String description,
            @Nullable String appointmentType,
            List<String> serviceTypes,
            List<String> specialties,
            @Nullable String practitionerId,
            @Nullable String practitionerDisplay,
            @Nullable String locationId,
            @Nullable String locationDisplay,
            boolean virtualIndicator) {
        Appointment appt = new Appointment();
        appt.setId(id);
        appt.setStatus(Appointment.AppointmentStatus.fromCode(status));
        appt.setStart(Date.from(start));
        if (end != null) {
            appt.setEnd(Date.from(end));
        }
        if (description != null) {
            appt.setDescription(description);
        }
        if (appointmentType != null || virtualIndicator) {
            CodeableConcept typeConcept = new CodeableConcept();
            if (appointmentType != null) {
                typeConcept.setText(appointmentType);
            }
            if (virtualIndicator) {
                typeConcept.addCoding(new Coding().setCode("VR").setDisplay("Virtual"));
            }
            appt.setAppointmentType(typeConcept);
        }
        appt.addServiceCategory(new CodeableConcept().setText("Appointment"));
        for (String serviceType : serviceTypes) {
            appt.addServiceType(new CodeableConcept().setText(serviceType));
        }
        for (String specialty : specialties) {
            appt.addSpecialty(new CodeableConcept().setText(specialty));
        }
        if (practitionerId != null) {
            Reference pracRef = new Reference("Practitioner/" + practitionerId);
            if (practitionerDisplay != null) {
                pracRef.setDisplay(practitionerDisplay);
            }
            appt.addParticipant().setActor(pracRef).setStatus(Appointment.ParticipationStatus.ACCEPTED);
        }
        if (locationId != null) {
            Reference locRef = new Reference("Location/" + locationId);
            if (locationDisplay != null) {
                locRef.setDisplay(locationDisplay);
            }
            appt.addParticipant().setActor(locRef).setStatus(Appointment.ParticipationStatus.ACCEPTED);
        }
        return appt;
    }

    public static Practitioner practitioner(String id, String displayName, List<String> qualifications) {
        Practitioner practitioner = new Practitioner();
        practitioner.setId(id);
        practitioner.addName(new HumanName().setText(displayName));
        for (String qualification : qualifications) {
            practitioner.addQualification().setCode(new CodeableConcept().setText(qualification));
        }
        return practitioner;
    }

    public static PractitionerRole practitionerRole(
            String id,
            String practitionerId,
            List<String> roles,
            List<String> specialties,
            List<String> locationIds,
            List<String> locationDisplays) {
        PractitionerRole role = new PractitionerRole();
        role.setId(id);
        role.setPractitioner(new Reference("Practitioner/" + practitionerId));
        for (String roleLabel : roles) {
            role.addCode(new CodeableConcept().setText(roleLabel));
        }
        for (String specialty : specialties) {
            role.addSpecialty(new CodeableConcept().setText(specialty));
        }
        for (int i = 0; i < locationIds.size(); i++) {
            Reference locRef = new Reference("Location/" + locationIds.get(i));
            if (i < locationDisplays.size()) {
                locRef.setDisplay(locationDisplays.get(i));
            }
            role.addLocation(locRef);
        }
        return role;
    }

    public static Location location(
            String id,
            String name,
            @Nullable String streetAddress,
            @Nullable String city,
            @Nullable String state,
            @Nullable String postalCode,
            @Nullable String phone,
            boolean virtualLocation) {
        Location location = new Location();
        location.setId(id);
        location.setName(name);
        if (streetAddress != null || city != null || state != null || postalCode != null) {
            Address address = new Address();
            if (streetAddress != null) {
                address.addLine(streetAddress);
            }
            if (city != null) {
                address.setCity(city);
            }
            if (state != null) {
                address.setState(state);
            }
            if (postalCode != null) {
                address.setPostalCode(postalCode);
            }
            location.setAddress(address);
        }
        if (phone != null) {
            location.addTelecom(new ContactPoint()
                    .setSystem(ContactPoint.ContactPointSystem.PHONE)
                    .setValue(phone));
        }
        if (virtualLocation) {
            location.setPhysicalType(
                    new CodeableConcept().addCoding(new Coding().setCode("vi").setDisplay("Virtual")));
        }
        return location;
    }

    public static ServiceRequest referral(
            String id,
            String status,
            @Nullable Instant authoredOn,
            @Nullable String requesterDisplay,
            List<String> categories,
            List<String> codes,
            List<String> performerDisplays,
            @Nullable String reasonText) {
        ServiceRequest request = new ServiceRequest();
        request.setId(id);
        request.setStatus(ServiceRequest.ServiceRequestStatus.fromCode(status));
        request.setIntent(ServiceRequest.ServiceRequestIntent.ORDER);
        if (authoredOn != null) {
            request.setAuthoredOn(Date.from(authoredOn));
        }
        if (requesterDisplay != null) {
            request.setRequester(new Reference().setDisplay(requesterDisplay));
        }
        for (String category : categories) {
            request.addCategory(new CodeableConcept().setText(category));
        }
        if (!codes.isEmpty()) {
            CodeableConcept codeConcept = new CodeableConcept().setText(codes.getFirst());
            for (int i = 1; i < codes.size(); i++) {
                codeConcept.addCoding(new Coding().setDisplay(codes.get(i)));
            }
            request.setCode(codeConcept);
        }
        for (String performerDisplay : performerDisplays) {
            request.addPerformer(new Reference().setDisplay(performerDisplay));
        }
        if (reasonText != null) {
            request.addReasonCode(new CodeableConcept().setText(reasonText));
        }
        return request;
    }

    public static Procedure procedure(
            String id,
            String status,
            String codeText,
            @Nullable Instant performedAt,
            @Nullable String practitionerId,
            @Nullable String performerDisplay,
            @Nullable String locationId,
            @Nullable String locationDisplay,
            List<String> bodySites) {
        Procedure proc = new Procedure();
        proc.setId(id);
        proc.setStatus(Procedure.ProcedureStatus.fromCode(status));
        proc.setCode(new CodeableConcept().setText(codeText));
        if (performedAt != null) {
            proc.setPerformed(new DateTimeType(Date.from(performedAt)));
        }
        if (practitionerId != null || performerDisplay != null) {
            Reference actor = new Reference();
            if (practitionerId != null) {
                actor.setReference("Practitioner/" + practitionerId);
            }
            if (performerDisplay != null) {
                actor.setDisplay(performerDisplay);
            }
            proc.addPerformer().setActor(actor);
        }
        if (locationId != null || locationDisplay != null) {
            Reference loc = new Reference();
            if (locationId != null) {
                loc.setReference("Location/" + locationId);
            }
            if (locationDisplay != null) {
                loc.setDisplay(locationDisplay);
            }
            proc.setLocation(loc);
        }
        for (String bodySite : bodySites) {
            proc.addBodySite(new CodeableConcept().setText(bodySite));
        }
        return proc;
    }

    public static MedicationRequest medicationRequest(
            String id,
            @Nullable String status,
            @Nullable String intent,
            List<String> categories,
            String display,
            @Nullable String dosage,
            @Nullable Instant authoredOn,
            @Nullable String requester,
            boolean doNotPerform) {
        MedicationRequest med = new MedicationRequest();
        med.setId(id);
        if (status != null && !status.isBlank()) {
            med.setStatus(MedicationRequest.MedicationRequestStatus.fromCode(status));
        }
        if (intent != null && !intent.isBlank()) {
            med.setIntent(MedicationRequest.MedicationRequestIntent.fromCode(intent));
        }
        for (String category : categories) {
            med.addCategory(new CodeableConcept().addCoding(new Coding().setCode(category)));
        }
        med.setMedication(new CodeableConcept().setText(display));
        if (dosage != null) {
            med.addDosageInstruction(new Dosage().setText(dosage));
        }
        if (authoredOn != null) {
            med.setAuthoredOnElement(new DateTimeType(Date.from(authoredOn)));
        }
        if (requester != null) {
            med.setRequester(new Reference().setDisplay(requester));
        }
        if (doNotPerform) {
            med.setDoNotPerformElement(new BooleanType(true));
        }
        return med;
    }
}
