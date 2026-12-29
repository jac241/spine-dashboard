package edu.jefferson.spine.fhir;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.DateClientParam;
import ca.uhn.fhir.rest.gclient.ReferenceClientParam;
import ca.uhn.fhir.rest.gclient.TokenClientParam;
import ca.uhn.fhir.rest.server.exceptions.AuthenticationException;
import ca.uhn.fhir.rest.server.exceptions.BaseServerResponseException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import ca.uhn.fhir.util.BundleUtil;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.hl7.fhir.r4.model.Address;
import org.hl7.fhir.r4.model.Appointment;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.ContactPoint;
import org.hl7.fhir.r4.model.HumanName;
import org.hl7.fhir.r4.model.Location;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.PractitionerRole;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.StringType;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Single HAPI FHIR R4 client implementation performing outpatient reads against either live Epic or
 * the loopback demo HAPI FHIR R4 server via {@link FhirClientFactory}.
 *
 * <p><strong>Data Provenance:</strong> Live reads via FHIR R4 API ({@code Appointment},
 * {@code Practitioner}, {@code PractitionerRole}, {@code Location}, {@code ServiceRequest}) using
 * lightweight per-call {@link IGenericClient} instances routed strictly by
 * {@link FhirCallContext} ({@code spine.fhir.base-url} with bearer token for
 * {@link FhirDataSource#EPIC}; {@code spine.demo.fhir-base-url} with no {@code Authorization}
 * header for {@link FhirDataSource#DEMO}). Logs contain structural counts, source enum, timings,
 * and HTTP status codes only — never bearer tokens, patient names, MRNs, addresses, phones, or raw
 * payloads.
 */
@Component
public class HapiFhirOutpatientGateway implements FhirOutpatientGateway {

    private static final Logger log = LoggerFactory.getLogger(HapiFhirOutpatientGateway.class);
    private static final List<String> ACTIVE_APPOINTMENT_STATUSES = List.of("booked", "arrived", "checked-in");

    private final FhirClientFactory clientFactory;
    private final FhirContext fhirContext;

    public HapiFhirOutpatientGateway(FhirClientFactory clientFactory, FhirContext fhirContext) {
        this.clientFactory = clientFactory;
        this.fhirContext = fhirContext;
    }

    @Override
    public List<FhirAppointmentSummary> fetchAppointments(
            String fhirPatientId,
            FhirCallContext callContext,
            String serviceCategory,
            Collection<String> statuses,
            LocalDate fromDate) {
        List<String> normalizedStatuses = statuses.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .distinct()
                .toList();
        if (normalizedStatuses.isEmpty()) {
            throw new IllegalArgumentException("At least one appointment status code is required");
        }

        long startNanos = System.nanoTime();
        IGenericClient client = clientFactory.newClient(callContext);
        Bundle bundle;
        try {
            bundle = client.search()
                    .forResource(Appointment.class)
                    .where(new ReferenceClientParam("patient").hasId(fhirPatientId))
                    .and(new TokenClientParam("service-category").exactly().code(serviceCategory))
                    .and(new TokenClientParam("status").exactly().codes(normalizedStatuses))
                    .and(new DateClientParam("date").afterOrEquals().day(fromDate.toString()))
                    .returnBundle(Bundle.class)
                    .execute();
        } catch (AuthenticationException ex) {
            log.warn(
                    "FHIR Appointment search failed: source={}, category={}, status=401, durationMs={}",
                    callContext.dataSource(),
                    serviceCategory,
                    elapsedMs(startNanos));
            throw new FhirUnauthorizedException("Upstream FHIR Appointment search returned 401", ex);
        } catch (RuntimeException ex) {
            log.warn(
                    "FHIR Appointment search failed: source={}, category={}, {}, durationMs={}",
                    callContext.dataSource(),
                    serviceCategory,
                    failureSummary(ex),
                    elapsedMs(startNanos));
            throw ex;
        }

        List<Appointment> resources = BundleUtil.toListOfResourcesOfType(fhirContext, bundle, Appointment.class);
        log.debug(
                "FHIR Appointment search completed: source={}, category={}, status=200, count={}, durationMs={}",
                callContext.dataSource(),
                serviceCategory,
                resources.size(),
                elapsedMs(startNanos));
        return resources.stream().map(HapiFhirOutpatientGateway::mapAppointment).toList();
    }

    @Override
    public List<FhirAppointmentSummary> fetchAppointments(
            String fhirPatientId, FhirCallContext callContext, String serviceCategory, LocalDate fromDate) {
        return fetchAppointments(fhirPatientId, callContext, serviceCategory, ACTIVE_APPOINTMENT_STATUSES, fromDate);
    }

    @Override
    public Optional<FhirPractitionerDetails> fetchPractitioner(String practitionerId, FhirCallContext callContext) {
        long startNanos = System.nanoTime();
        IGenericClient client = clientFactory.newClient(callContext);
        Practitioner practitioner;
        try {
            practitioner = client.read()
                    .resource(Practitioner.class)
                    .withId(practitionerId)
                    .execute();
        } catch (AuthenticationException ex) {
            log.warn(
                    "FHIR Practitioner read failed: source={}, status=401, durationMs={}",
                    callContext.dataSource(),
                    elapsedMs(startNanos));
            throw new FhirUnauthorizedException("Upstream FHIR Practitioner read returned 401", ex);
        } catch (ResourceNotFoundException ex) {
            log.debug(
                    "FHIR Practitioner read completed: source={}, status=404, found=false, durationMs={}",
                    callContext.dataSource(),
                    elapsedMs(startNanos));
            return Optional.empty();
        } catch (RuntimeException ex) {
            log.warn(
                    "FHIR Practitioner read failed: source={}, {}, durationMs={}",
                    callContext.dataSource(),
                    failureSummary(ex),
                    elapsedMs(startNanos));
            throw ex;
        }

        log.debug(
                "FHIR Practitioner read completed: source={}, status=200, found=true, durationMs={}",
                callContext.dataSource(),
                elapsedMs(startNanos));
        return Optional.of(mapPractitioner(practitionerId, practitioner));
    }

    @Override
    public List<FhirPractitionerRoleDetails> fetchPractitionerRoles(
            String practitionerId, FhirCallContext callContext) {
        long startNanos = System.nanoTime();
        IGenericClient client = clientFactory.newClient(callContext);
        Bundle bundle;
        try {
            bundle = client.search()
                    .forResource(PractitionerRole.class)
                    .where(new ReferenceClientParam("practitioner").hasId(practitionerId))
                    .returnBundle(Bundle.class)
                    .execute();
        } catch (AuthenticationException ex) {
            log.warn(
                    "FHIR PractitionerRole search failed: source={}, status=401, durationMs={}",
                    callContext.dataSource(),
                    elapsedMs(startNanos));
            throw new FhirUnauthorizedException("Upstream FHIR PractitionerRole search returned 401", ex);
        } catch (RuntimeException ex) {
            log.warn(
                    "FHIR PractitionerRole search failed: source={}, {}, durationMs={}",
                    callContext.dataSource(),
                    failureSummary(ex),
                    elapsedMs(startNanos));
            throw ex;
        }

        List<PractitionerRole> resources =
                BundleUtil.toListOfResourcesOfType(fhirContext, bundle, PractitionerRole.class);
        log.debug(
                "FHIR PractitionerRole search completed: source={}, status=200, count={}, durationMs={}",
                callContext.dataSource(),
                resources.size(),
                elapsedMs(startNanos));
        return resources.stream()
                .map(HapiFhirOutpatientGateway::mapPractitionerRole)
                .toList();
    }

    @Override
    public Optional<FhirLocationDetails> fetchLocation(String locationId, FhirCallContext callContext) {
        long startNanos = System.nanoTime();
        IGenericClient client = clientFactory.newClient(callContext);
        Location location;
        try {
            location = client.read().resource(Location.class).withId(locationId).execute();
        } catch (AuthenticationException ex) {
            log.warn(
                    "FHIR Location read failed: source={}, status=401, durationMs={}",
                    callContext.dataSource(),
                    elapsedMs(startNanos));
            throw new FhirUnauthorizedException("Upstream FHIR Location read returned 401", ex);
        } catch (ResourceNotFoundException ex) {
            log.debug(
                    "FHIR Location read completed: source={}, status=404, found=false, durationMs={}",
                    callContext.dataSource(),
                    elapsedMs(startNanos));
            return Optional.empty();
        } catch (RuntimeException ex) {
            log.warn(
                    "FHIR Location read failed: source={}, {}, durationMs={}",
                    callContext.dataSource(),
                    failureSummary(ex),
                    elapsedMs(startNanos));
            throw ex;
        }

        log.debug(
                "FHIR Location read completed: source={}, status=200, found=true, durationMs={}",
                callContext.dataSource(),
                elapsedMs(startNanos));
        return Optional.of(mapLocation(locationId, location));
    }

    @Override
    public List<FhirReferralSummary> fetchActiveReferrals(String fhirPatientId, FhirCallContext callContext) {
        long startNanos = System.nanoTime();
        IGenericClient client = clientFactory.newClient(callContext);
        Bundle bundle;
        try {
            bundle = client.search()
                    .forResource(ServiceRequest.class)
                    .where(new ReferenceClientParam("patient").hasId(fhirPatientId))
                    .and(new TokenClientParam("status").exactly().code("active"))
                    .returnBundle(Bundle.class)
                    .execute();
        } catch (AuthenticationException ex) {
            log.warn(
                    "FHIR ServiceRequest search failed: source={}, status=401, durationMs={}",
                    callContext.dataSource(),
                    elapsedMs(startNanos));
            throw new FhirUnauthorizedException("Upstream FHIR ServiceRequest search returned 401", ex);
        } catch (RuntimeException ex) {
            log.warn(
                    "FHIR ServiceRequest search failed: source={}, {}, durationMs={}",
                    callContext.dataSource(),
                    failureSummary(ex),
                    elapsedMs(startNanos));
            throw ex;
        }

        List<ServiceRequest> resources = BundleUtil.toListOfResourcesOfType(fhirContext, bundle, ServiceRequest.class);
        log.debug(
                "FHIR ServiceRequest search completed: source={}, status=200, count={}, durationMs={}",
                callContext.dataSource(),
                resources.size(),
                elapsedMs(startNanos));
        return resources.stream().map(HapiFhirOutpatientGateway::mapReferral).toList();
    }

    private static long elapsedMs(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }

    private static String failureSummary(RuntimeException ex) {
        if (ex instanceof BaseServerResponseException serverEx) {
            return "status=" + serverEx.getStatusCode();
        }
        return "error=" + ex.getClass().getSimpleName();
    }

    private static FhirAppointmentSummary mapAppointment(Appointment appointment) {
        String id = idPart(appointment.getIdElement().getIdPart());
        String status =
                appointment.hasStatus() ? appointment.getStatus().toCode().toLowerCase(Locale.ROOT) : "";
        Instant start = toInstant(appointment.getStart());
        Instant end = toInstant(appointment.getEnd());
        String description = cleanText(appointment.getDescription());
        String appointmentType = appointment.hasAppointmentType()
                ? firstNonBlank(extractConceptLabels(List.of(appointment.getAppointmentType())))
                : null;
        List<String> serviceCategories = extractConceptLabels(appointment.getServiceCategory());
        List<String> serviceTypes = extractConceptLabels(appointment.getServiceType());
        List<String> specialties = extractConceptLabels(appointment.getSpecialty());
        List<String> reasons = extractConceptLabels(appointment.getReasonCode());

        String practitionerId = null;
        String practitionerDisplay = null;
        String locationId = null;
        String locationDisplay = null;
        for (Appointment.AppointmentParticipantComponent participant : appointment.getParticipant()) {
            if (!participant.hasActor()) {
                continue;
            }
            Reference actor = participant.getActor();
            String reference = actor.hasReference() ? actor.getReference() : null;
            String display = cleanText(actor.getDisplay());
            if (practitionerId == null && isResourceReference(reference, "Practitioner")) {
                practitionerId = extractResourceId(reference, "Practitioner");
                practitionerDisplay = display;
            } else if (locationId == null && isResourceReference(reference, "Location")) {
                locationId = extractResourceId(reference, "Location");
                locationDisplay = display;
            }
        }

        boolean virtualIndicator = isVirtualAppointment(appointment);
        return FhirAppointmentSummary.builder(id, status)
                .start(start)
                .end(end)
                .description(description)
                .appointmentType(appointmentType)
                .serviceCategories(serviceCategories)
                .serviceTypes(serviceTypes)
                .specialties(specialties)
                .reasons(reasons)
                .practitionerId(practitionerId)
                .practitionerDisplay(practitionerDisplay)
                .locationId(locationId)
                .locationDisplay(locationDisplay)
                .virtualIndicator(virtualIndicator)
                .build();
    }

    private static boolean isVirtualAppointment(Appointment appointment) {
        if (appointment.hasAppointmentType()) {
            for (Coding coding : appointment.getAppointmentType().getCoding()) {
                String code = cleanText(coding.getCode());
                if (code != null) {
                    String upper = code.toUpperCase(Locale.ROOT);
                    if (upper.equals("VR") || upper.equals("VIDEO") || upper.equals("VIRTUAL")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static FhirPractitionerDetails mapPractitioner(String fallbackId, Practitioner practitioner) {
        String id = idPart(practitioner.getIdElement().getIdPart());
        if (id.isEmpty()) {
            id = fallbackId;
        }
        String displayName = extractDisplayName(practitioner.getName());
        Set<String> qualifications = new LinkedHashSet<>();
        for (Practitioner.PractitionerQualificationComponent qualification : practitioner.getQualification()) {
            if (qualification.hasCode()) {
                String text = cleanText(qualification.getCode().getText());
                if (text != null) {
                    qualifications.add(text);
                }
                for (Coding coding : qualification.getCode().getCoding()) {
                    String code = cleanText(coding.getCode());
                    if (code != null) {
                        qualifications.add(code);
                    }
                }
            }
        }
        return new FhirPractitionerDetails(id, displayName, List.copyOf(qualifications));
    }

    private static FhirPractitionerRoleDetails mapPractitionerRole(PractitionerRole role) {
        String id = idPart(role.getIdElement().getIdPart());
        String practitionerId = role.hasPractitioner()
                ? extractResourceId(role.getPractitioner().getReference(), "Practitioner")
                : null;
        List<String> roles = extractConceptLabels(role.getCode());
        List<String> specialties = extractConceptLabels(role.getSpecialty());
        List<String> locationIds = new ArrayList<>();
        List<String> locationDisplays = new ArrayList<>();
        for (Reference locationRef : role.getLocation()) {
            String locId = extractResourceReferenceId(locationRef, "Location");
            if (locId != null) {
                locationIds.add(locId);
            }
            String display = cleanText(locationRef.getDisplay());
            if (display != null) {
                locationDisplays.add(display);
            }
        }
        return FhirPractitionerRoleDetails.builder(id)
                .practitionerId(practitionerId)
                .roles(roles)
                .specialties(specialties)
                .locationIds(locationIds)
                .locationDisplays(locationDisplays)
                .build();
    }

    private static FhirLocationDetails mapLocation(String fallbackId, Location location) {
        String id = idPart(location.getIdElement().getIdPart());
        if (id.isEmpty()) {
            id = fallbackId;
        }
        String name = cleanText(location.getName());
        String streetAddress = null;
        String formattedAddress = null;
        if (location.hasAddress()) {
            Address address = location.getAddress();
            List<String> lines = address.getLine().stream()
                    .map(StringType::getValue)
                    .map(HapiFhirOutpatientGateway::cleanText)
                    .filter(s -> s != null)
                    .toList();
            if (!lines.isEmpty()) {
                streetAddress = String.join(", ", lines);
                List<String> parts = new ArrayList<>();
                parts.add(streetAddress);
                String city = cleanText(address.getCity());
                String state = cleanText(address.getState());
                String postal = cleanText(address.getPostalCode());
                StringBuilder region = new StringBuilder();
                if (state != null) {
                    region.append(state);
                }
                if (postal != null) {
                    if (!region.isEmpty()) {
                        region.append(' ');
                    }
                    region.append(postal);
                }
                if (city != null) {
                    parts.add(city);
                }
                if (!region.isEmpty()) {
                    parts.add(region.toString());
                }
                formattedAddress = String.join(", ", parts);
            } else {
                String text = cleanText(address.getText());
                if (text != null) {
                    streetAddress = text;
                    formattedAddress = text;
                }
            }
        }

        String phone = null;
        for (ContactPoint telecom : location.getTelecom()) {
            if (telecom.getSystem() == ContactPoint.ContactPointSystem.PHONE) {
                String value = cleanText(telecom.getValue());
                if (value != null) {
                    phone = value;
                    break;
                }
            }
        }

        boolean virtualLocation = isVirtualLocation(location);
        return FhirLocationDetails.builder(id)
                .name(name)
                .streetAddress(streetAddress)
                .formattedAddress(formattedAddress)
                .phone(phone)
                .virtualLocation(virtualLocation)
                .build();
    }

    private static boolean isVirtualLocation(Location location) {
        if (location.hasPhysicalType()) {
            for (Coding coding : location.getPhysicalType().getCoding()) {
                String code = cleanText(coding.getCode());
                if (code != null && code.equalsIgnoreCase("vi")) {
                    return true;
                }
                String display = cleanText(coding.getDisplay());
                if (display != null && display.toLowerCase(Locale.ROOT).contains("virtual")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static FhirReferralSummary mapReferral(ServiceRequest request) {
        String id = idPart(request.getIdElement().getIdPart());
        String status = request.hasStatus() ? request.getStatus().toCode().toLowerCase(Locale.ROOT) : "";
        Instant authoredOn = toInstant(request.getAuthoredOn());
        String requesterDisplay =
                request.hasRequester() ? cleanText(request.getRequester().getDisplay()) : null;
        List<String> categories = extractConceptLabels(request.getCategory());
        List<String> codes = request.hasCode() ? extractConceptLabels(List.of(request.getCode())) : List.of();
        List<String> performerDisplays = new ArrayList<>();
        for (Reference performer : request.getPerformer()) {
            String display = cleanText(performer.getDisplay());
            if (display != null) {
                performerDisplays.add(display);
            }
        }
        String reasonText = firstNonBlank(extractConceptLabels(request.getReasonCode()));
        return FhirReferralSummary.builder(id, status)
                .authoredOn(authoredOn)
                .requesterDisplay(requesterDisplay)
                .categories(categories)
                .codes(codes)
                .performerDisplays(performerDisplays)
                .reasonText(reasonText)
                .build();
    }

    private static List<String> extractConceptLabels(List<CodeableConcept> concepts) {
        Set<String> labels = new LinkedHashSet<>();
        for (CodeableConcept concept : concepts) {
            if (concept == null) {
                continue;
            }
            String text = cleanText(concept.getText());
            if (text != null) {
                labels.add(text);
            }
            boolean addedCoding = false;
            for (Coding coding : concept.getCoding()) {
                String display = cleanText(coding.getDisplay());
                if (display != null) {
                    labels.add(display);
                    addedCoding = true;
                }
            }
            if (!addedCoding) {
                for (Coding coding : concept.getCoding()) {
                    String code = cleanText(coding.getCode());
                    if (code != null) {
                        labels.add(code);
                    }
                }
            }
        }
        return List.copyOf(labels);
    }

    private static @Nullable String extractDisplayName(List<HumanName> names) {
        if (names.isEmpty()) {
            return null;
        }
        HumanName chosen = names.stream()
                .filter(n -> n.getUse() == HumanName.NameUse.OFFICIAL)
                .findFirst()
                .orElse(names.getFirst());
        String text = cleanText(chosen.getText());
        if (text != null) {
            return text;
        }
        return cleanText(chosen.getNameAsSingleString());
    }

    private static boolean isResourceReference(@Nullable String reference, String resourceType) {
        return extractResourceId(reference, resourceType) != null;
    }

    private static @Nullable String extractResourceReferenceId(@Nullable Reference ref, String resourceType) {
        if (ref == null || !ref.hasReference()) {
            return null;
        }
        return extractResourceId(ref.getReference(), resourceType);
    }

    private static @Nullable String extractResourceId(@Nullable String reference, String resourceType) {
        if (reference == null || reference.isBlank()) {
            return null;
        }
        String marker = resourceType + "/";
        String trimmed = reference.trim();
        int idx = trimmed.lastIndexOf(marker);
        if (idx < 0) {
            return null;
        }
        String id = trimmed.substring(idx + marker.length());
        int queryIdx = id.indexOf('?');
        if (queryIdx >= 0) {
            id = id.substring(0, queryIdx);
        }
        int slashIdx = id.indexOf('/');
        if (slashIdx >= 0) {
            id = id.substring(0, slashIdx);
        }
        return id.isBlank() ? null : id;
    }

    private static @Nullable Instant toInstant(@Nullable Date date) {
        return date == null ? null : date.toInstant();
    }

    private static String idPart(@Nullable String id) {
        return id == null ? "" : id.trim();
    }

    private static @Nullable String cleanText(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static @Nullable String firstNonBlank(List<String> values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
