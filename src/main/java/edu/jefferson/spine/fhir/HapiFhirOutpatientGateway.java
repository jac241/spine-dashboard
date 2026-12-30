package edu.jefferson.spine.fhir;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.model.api.TemporalPrecisionEnum;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.gclient.DateClientParam;
import ca.uhn.fhir.rest.gclient.ReferenceClientParam;
import ca.uhn.fhir.rest.gclient.TokenClientParam;
import ca.uhn.fhir.rest.server.exceptions.AuthenticationException;
import ca.uhn.fhir.rest.server.exceptions.BaseServerResponseException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import edu.jefferson.spine.config.OutpatientProperties;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.hl7.fhir.instance.model.api.IBaseBundle;
import org.hl7.fhir.instance.model.api.IBaseResource;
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
import org.hl7.fhir.r4.model.Medication;
import org.hl7.fhir.r4.model.MedicationRequest;
import org.hl7.fhir.r4.model.Practitioner;
import org.hl7.fhir.r4.model.PractitionerRole;
import org.hl7.fhir.r4.model.Procedure;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ServiceRequest;
import org.hl7.fhir.r4.model.StringType;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Single HAPI FHIR R4 client implementation performing outpatient reads against either live Epic or
 * the loopback demo HAPI FHIR R4 server via {@link FhirClientFactory}.
 *
 * <p><strong>Data Provenance:</strong> Live reads via FHIR R4 API ({@code Appointment},
 * {@code Practitioner}, {@code PractitionerRole}, {@code Location}, {@code ServiceRequest},
 * {@code Procedure}, {@code MedicationRequest}) using lightweight per-call {@link IGenericClient}
 * instances routed strictly by {@link FhirCallContext} ({@code spine.fhir.base-url} with bearer
 * token for {@link FhirDataSource#EPIC}; {@code spine.demo.fhir-base-url} with no
 * {@code Authorization} header for {@link FhirDataSource#DEMO}). Logs contain structural counts,
 * source enum, timings, and HTTP status codes only — never bearer tokens, patient names, MRNs,
 * addresses, phones, or raw payloads.
 */
@Component
public class HapiFhirOutpatientGateway implements FhirOutpatientGateway {

    private static final Logger log = LoggerFactory.getLogger(HapiFhirOutpatientGateway.class);
    private static final List<String> ACTIVE_APPOINTMENT_STATUSES = List.of("booked", "arrived", "checked-in");
    private static final int MAX_SEARCH_PAGES = 20;

    private final FhirClientFactory clientFactory;
    private final OutpatientProperties outpatientProperties;

    @Autowired
    public HapiFhirOutpatientGateway(FhirClientFactory clientFactory, OutpatientProperties outpatientProperties) {
        this.clientFactory = clientFactory;
        this.outpatientProperties = outpatientProperties;
    }

    /**
     * Compatibility constructor defaulting clinic display timezone to
     * {@link OutpatientProperties#defaults()}.
     *
     * @param clientFactory factory constructing per-call clients routed by {@link FhirCallContext}
     * @param fhirContext shared R4 {@link FhirContext} retained for constructor compatibility
     */
    public HapiFhirOutpatientGateway(FhirClientFactory clientFactory, FhirContext fhirContext) {
        this(clientFactory, OutpatientProperties.defaults());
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
        PaginatedResources<Appointment> paginated;
        try {
            Bundle firstPage = client.search()
                    .forResource(Appointment.class)
                    .where(new ReferenceClientParam("patient").hasId(fhirPatientId))
                    .and(new TokenClientParam("service-category").exactly().code(serviceCategory))
                    .and(new TokenClientParam("status").exactly().codes(normalizedStatuses))
                    .and(new DateClientParam("date").afterOrEquals().day(fromDate.toString()))
                    .returnBundle(Bundle.class)
                    .execute();
            paginated = fetchAllPages(client, firstPage, Appointment.class);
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

        List<Appointment> resources = paginated.resources();
        log.debug(
                "FHIR Appointment search completed: source={}, category={}, status=200, pages={}, count={}, durationMs={}",
                callContext.dataSource(),
                serviceCategory,
                paginated.pageCount(),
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
        PaginatedResources<PractitionerRole> paginated;
        try {
            Bundle firstPage = client.search()
                    .forResource(PractitionerRole.class)
                    .where(new ReferenceClientParam("practitioner").hasId(practitionerId))
                    .returnBundle(Bundle.class)
                    .execute();
            paginated = fetchAllPages(client, firstPage, PractitionerRole.class);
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

        List<PractitionerRole> resources = paginated.resources();
        log.debug(
                "FHIR PractitionerRole search completed: source={}, status=200, pages={}, count={}, durationMs={}",
                callContext.dataSource(),
                paginated.pageCount(),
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
        PaginatedResources<ServiceRequest> paginated;
        try {
            Bundle firstPage = client.search()
                    .forResource(ServiceRequest.class)
                    .where(new ReferenceClientParam("patient").hasId(fhirPatientId))
                    .and(new TokenClientParam("status").exactly().code("active"))
                    .returnBundle(Bundle.class)
                    .execute();
            paginated = fetchAllPages(client, firstPage, ServiceRequest.class);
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

        List<ServiceRequest> resources = paginated.resources();
        log.debug(
                "FHIR ServiceRequest search completed: source={}, status=200, pages={}, count={}, durationMs={}",
                callContext.dataSource(),
                paginated.pageCount(),
                resources.size(),
                elapsedMs(startNanos));
        return resources.stream().map(HapiFhirOutpatientGateway::mapReferral).toList();
    }

    @Override
    public List<FhirProcedureSummary> fetchProcedures(String fhirPatientId, FhirCallContext callContext) {
        long startNanos = System.nanoTime();
        IGenericClient client = clientFactory.newClient(callContext);
        URI serverBaseUri = normalizeServerBaseUri(client.getServerBase());
        ZoneId clinicZone = outpatientProperties.clinicTimezone();
        PaginatedResources<Procedure> paginated;
        try {
            Bundle firstPage = client.search()
                    .forResource(Procedure.class)
                    .where(new ReferenceClientParam("patient").hasId(fhirPatientId))
                    .returnBundle(Bundle.class)
                    .execute();
            paginated = fetchAllPages(client, firstPage, Procedure.class);
        } catch (AuthenticationException ex) {
            log.warn(
                    "FHIR Procedure search failed: source={}, status=401, durationMs={}",
                    callContext.dataSource(),
                    elapsedMs(startNanos));
            throw new FhirUnauthorizedException("Upstream FHIR Procedure search returned 401", ex);
        } catch (RuntimeException ex) {
            log.warn(
                    "FHIR Procedure search failed: source={}, {}, durationMs={}",
                    callContext.dataSource(),
                    failureSummary(ex),
                    elapsedMs(startNanos));
            throw ex;
        }

        List<Procedure> resources = paginated.resources();
        log.debug(
                "FHIR Procedure search completed: source={}, status=200, pages={}, count={}, durationMs={}",
                callContext.dataSource(),
                paginated.pageCount(),
                resources.size(),
                elapsedMs(startNanos));
        return resources.stream()
                .map(procedure -> mapProcedure(procedure, serverBaseUri, clinicZone))
                .toList();
    }

    @Override
    public List<FhirMedicationRequestSummary> fetchMedicationRequests(
            String fhirPatientId, FhirCallContext callContext) {
        long startNanos = System.nanoTime();
        IGenericClient client = clientFactory.newClient(callContext);
        ZoneId clinicZone = outpatientProperties.clinicTimezone();
        PaginatedResources<MedicationRequest> paginated;
        try {
            Bundle firstPage = client.search()
                    .forResource(MedicationRequest.class)
                    .where(new ReferenceClientParam("patient").hasId(fhirPatientId))
                    .and(new TokenClientParam("status").exactly().code("active"))
                    .and(new TokenClientParam("category").exactly().codes("community", "discharge"))
                    .returnBundle(Bundle.class)
                    .execute();
            paginated = fetchAllPages(client, firstPage, MedicationRequest.class);
        } catch (AuthenticationException ex) {
            log.warn(
                    "FHIR MedicationRequest search failed: source={}, status=401, durationMs={}",
                    callContext.dataSource(),
                    elapsedMs(startNanos));
            throw new FhirUnauthorizedException("Upstream FHIR MedicationRequest search returned 401", ex);
        } catch (RuntimeException ex) {
            log.warn(
                    "FHIR MedicationRequest search failed: source={}, {}, durationMs={}",
                    callContext.dataSource(),
                    failureSummary(ex),
                    elapsedMs(startNanos));
            throw ex;
        }

        List<MedicationRequest> resources = paginated.resources();
        log.debug(
                "FHIR MedicationRequest search completed: source={}, status=200, pages={}, count={}, durationMs={}",
                callContext.dataSource(),
                paginated.pageCount(),
                resources.size(),
                elapsedMs(startNanos));
        return resources.stream()
                .map(request -> mapMedicationRequest(request, clinicZone))
                .toList();
    }

    private <T extends IBaseResource> PaginatedResources<T> fetchAllPages(
            IGenericClient client, @Nullable Bundle firstPage, Class<T> resourceType) {
        if (firstPage == null) {
            throw new FhirDataUnavailableException("FHIR search returned empty bundle");
        }
        List<T> collected = new ArrayList<>();
        Set<String> seenIds = new LinkedHashSet<>();
        Set<String> visitedNextUrls = new LinkedHashSet<>();
        Bundle current = firstPage;
        int pageCount = 1;

        while (true) {
            for (Bundle.BundleEntryComponent entry : current.getEntry()) {
                if (entry == null || !entry.hasResource()) {
                    continue;
                }
                if (entry.hasSearch() && entry.getSearch().hasMode()) {
                    Bundle.SearchEntryMode mode = entry.getSearch().getMode();
                    if (mode != null && mode != Bundle.SearchEntryMode.MATCH) {
                        continue;
                    }
                }
                if (resourceType.isInstance(entry.getResource())) {
                    T resource = resourceType.cast(entry.getResource());
                    String resourceId = idPart(resource.getIdElement().getIdPart());
                    if (resourceId.isEmpty() || seenIds.add(resourceId)) {
                        collected.add(resource);
                    }
                }
            }

            Bundle.BundleLinkComponent nextLink = current.getLink(IBaseBundle.LINK_NEXT);
            if (nextLink == null) {
                break;
            }
            String rawNextUrl = cleanText(nextLink.getUrl());
            if (rawNextUrl == null) {
                throw new FhirDataUnavailableException("FHIR pagination link is missing a URL");
            }
            if (Thread.currentThread().isInterrupted()) {
                throw new FhirDataUnavailableException("Interrupted while paginating FHIR search");
            }
            if (!visitedNextUrls.add(rawNextUrl)) {
                throw new FhirDataUnavailableException("Detected cyclic FHIR pagination link");
            }
            if (pageCount >= MAX_SEARCH_PAGES) {
                throw new FhirDataUnavailableException(
                        "Exceeded maximum FHIR pagination pages (" + MAX_SEARCH_PAGES + ")");
            }

            Bundle nextPage = client.loadPage().next(current).execute();
            if (nextPage == null) {
                throw new FhirDataUnavailableException("FHIR pagination returned empty bundle");
            }
            current = nextPage;
            pageCount++;
        }

        return new PaginatedResources<>(List.copyOf(collected), pageCount);
    }

    private static URI normalizeServerBaseUri(String serverBase) {
        URI parsed = URI.create(serverBase.trim()).normalize();
        String path = parsed.getPath();
        String normalizedPath = path == null ? "" : stripTrailingSlashes(path);
        return URI.create(parsed.getScheme() + "://" + parsed.getRawAuthority() + normalizedPath);
    }

    private static boolean isSameFhirServerBase(URI serverBaseUri, URI candidateUri) {
        String baseScheme = serverBaseUri.getScheme();
        String candidateScheme = candidateUri.getScheme();
        String baseHost = serverBaseUri.getHost();
        String candidateHost = candidateUri.getHost();
        if (baseScheme == null || candidateScheme == null || baseHost == null || candidateHost == null) {
            return false;
        }
        if (!baseScheme.equalsIgnoreCase(candidateScheme)
                || !baseHost.equalsIgnoreCase(candidateHost)
                || effectivePort(serverBaseUri) != effectivePort(candidateUri)
                || !Objects.equals(serverBaseUri.getUserInfo(), candidateUri.getUserInfo())) {
            return false;
        }
        String basePath = stripTrailingSlashes(serverBaseUri.getPath() == null ? "" : serverBaseUri.getPath());
        String candidatePath = candidateUri.getPath() == null ? "" : candidateUri.getPath();
        if (basePath.isEmpty()) {
            return candidatePath.isEmpty() || candidatePath.startsWith("/");
        }
        return candidatePath.equals(basePath) || candidatePath.startsWith(basePath + "/");
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        String scheme = uri.getScheme();
        if (scheme != null && scheme.equalsIgnoreCase("https")) {
            return 443;
        }
        if (scheme != null && scheme.equalsIgnoreCase("http")) {
            return 80;
        }
        return -1;
    }

    private static String stripTrailingSlashes(String path) {
        int end = path.length();
        while (end > 0 && path.charAt(end - 1) == '/') {
            end--;
        }
        return path.substring(0, end);
    }

    private record PaginatedResources<T>(List<T> resources, int pageCount) {}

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
        Appointment.AppointmentStatus rawStatus = appointment.getStatus();
        String status = rawStatus != null ? normalizeCode(rawStatus.toCode()) : "";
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
                    .filter(Objects::nonNull)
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
        ServiceRequest.ServiceRequestStatus rawStatus = request.getStatus();
        String status = rawStatus != null ? normalizeCode(rawStatus.toCode()) : "";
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

    private static FhirProcedureSummary mapProcedure(Procedure procedure, URI serverBaseUri, ZoneId clinicZone) {
        String id = idPart(procedure.getIdElement().getIdPart());
        Procedure.ProcedureStatus rawStatus = procedure.getStatus();
        String status = rawStatus != null ? normalizeCode(rawStatus.toCode()) : "";
        List<String> codeLabels = procedure.hasCode() ? extractConceptLabels(List.of(procedure.getCode())) : List.of();
        String codeText = procedure.hasCode()
                ? firstNonBlank(cleanText(procedure.getCode().getText()), firstNonBlank(codeLabels))
                : null;
        Instant performedAt = extractProcedurePerformedAt(procedure, clinicZone);

        String performerPractitionerId = null;
        String performerDisplay = null;
        for (Procedure.ProcedurePerformerComponent performer : procedure.getPerformer()) {
            if (!performer.hasActor()) {
                continue;
            }
            Reference actor = performer.getActor();
            String reference = actor.hasReference() ? actor.getReference() : null;
            String localPractitionerId = extractLocalResourceId(reference, "Practitioner", serverBaseUri);
            String display = cleanText(actor.getDisplay());
            if (localPractitionerId != null || display != null) {
                performerPractitionerId = localPractitionerId;
                performerDisplay = display;
                break;
            }
        }

        String locationId = null;
        String locationDisplay = null;
        if (procedure.hasLocation()) {
            Reference location = procedure.getLocation();
            String locRef = location.hasReference() ? location.getReference() : null;
            locationId = extractLocalResourceId(locRef, "Location", serverBaseUri);
            locationDisplay = cleanText(location.getDisplay());
        }

        List<String> bodySites = extractConceptDisplayLabels(procedure.getBodySite());
        return FhirProcedureSummary.builder(id, status)
                .codeText(codeText)
                .codeLabels(codeLabels)
                .performedAt(performedAt)
                .performerPractitionerId(performerPractitionerId)
                .performerDisplay(performerDisplay)
                .locationId(locationId)
                .locationDisplay(locationDisplay)
                .bodySites(bodySites)
                .build();
    }

    private static FhirMedicationRequestSummary mapMedicationRequest(MedicationRequest request, ZoneId clinicZone) {
        String id = idPart(request.getIdElement().getIdPart());
        MedicationRequest.MedicationRequestStatus rawStatus = request.getStatus();
        String status = rawStatus != null ? normalizeCode(rawStatus.toCode()) : "";
        MedicationRequest.MedicationRequestIntent rawIntent = request.getIntent();
        String intent = rawIntent != null ? normalizeCode(rawIntent.toCode()) : null;
        BooleanType doNotPerformElement = request.getDoNotPerformElement();
        boolean doNotPerform = doNotPerformElement != null && Boolean.TRUE.equals(doNotPerformElement.getValue());

        Set<String> categories = new LinkedHashSet<>();
        for (CodeableConcept category : request.getCategory()) {
            boolean addedCategoryValue = false;
            for (Coding coding : category.getCoding()) {
                String code = cleanText(coding.getCode());
                if (code != null) {
                    categories.add(normalizeCode(code));
                    addedCategoryValue = true;
                }
            }
            if (!addedCategoryValue) {
                for (Coding coding : category.getCoding()) {
                    String display = cleanText(coding.getDisplay());
                    if (display != null) {
                        categories.add(normalizeCode(display));
                        addedCategoryValue = true;
                    }
                }
            }
            if (!addedCategoryValue) {
                String categoryText = cleanText(category.getText());
                if (categoryText != null) {
                    categories.add(normalizeCode(categoryText));
                }
            }
        }

        Set<String> medicationLabels = new LinkedHashSet<>();
        String medicationDisplay = null;
        if (request.hasMedicationCodeableConcept()) {
            CodeableConcept concept = request.getMedicationCodeableConcept();
            addConceptClassificationLabels(concept, medicationLabels);
            medicationDisplay = extractPreferredConceptDisplay(concept);
        } else if (request.hasMedicationReference()) {
            Reference medRef = request.getMedicationReference();
            String refDisplay = cleanText(medRef.getDisplay());
            if (refDisplay != null) {
                medicationLabels.add(refDisplay);
            }
            Medication containedMed = resolveContainedMedication(request, medRef);
            String containedDisplay = null;
            if (containedMed != null && containedMed.hasCode()) {
                CodeableConcept containedCode = containedMed.getCode();
                addConceptClassificationLabels(containedCode, medicationLabels);
                containedDisplay = extractPreferredConceptDisplay(containedCode);
            }
            medicationDisplay = firstNonBlank(cleanDisplayText(medRef.getDisplay()), containedDisplay);
        }

        String dosageInstruction = extractDosageInstruction(request.getDosageInstruction());
        Instant authoredOn = dateTimeToInstant(request.getAuthoredOnElement(), clinicZone);
        String requesterDisplay =
                request.hasRequester() ? cleanText(request.getRequester().getDisplay()) : null;

        return FhirMedicationRequestSummary.builder(id, status)
                .intent(intent)
                .categories(List.copyOf(categories))
                .medicationLabels(List.copyOf(medicationLabels))
                .medicationDisplay(medicationDisplay)
                .dosageInstruction(dosageInstruction)
                .authoredOn(authoredOn)
                .requesterDisplay(requesterDisplay)
                .doNotPerform(doNotPerform)
                .build();
    }

    private static @Nullable Medication resolveContainedMedication(MedicationRequest request, Reference medRef) {
        String rawRef = cleanText(medRef.getReference());
        if (rawRef == null || !rawRef.startsWith("#")) {
            return null;
        }
        String targetId = rawRef.substring(1).trim();
        if (targetId.isEmpty()) {
            return null;
        }
        if (medRef.getResource() instanceof Medication inlineMed) {
            return inlineMed;
        }
        for (Resource contained : request.getContained()) {
            if (contained instanceof Medication med) {
                String idPartValue = stripLeadingHash(idPart(med.getIdElement().getIdPart()));
                String rawId = stripLeadingHash(idPart(med.getId()));
                if (targetId.equals(idPartValue) || targetId.equals(rawId)) {
                    return med;
                }
            }
        }
        return null;
    }

    private static String stripLeadingHash(String value) {
        return value.startsWith("#") ? value.substring(1).trim() : value;
    }

    private static void addConceptClassificationLabels(CodeableConcept concept, Set<String> target) {
        String text = cleanText(concept.getText());
        if (text != null) {
            target.add(text);
        }
        for (Coding coding : concept.getCoding()) {
            String display = cleanText(coding.getDisplay());
            if (display != null) {
                target.add(display);
            }
            String code = cleanText(coding.getCode());
            if (code != null) {
                target.add(code);
            }
        }
    }

    private static @Nullable String extractPreferredConceptDisplay(CodeableConcept concept) {
        String text = cleanDisplayText(concept.getText());
        if (text != null) {
            return text;
        }
        for (Coding coding : concept.getCoding()) {
            String display = cleanDisplayText(coding.getDisplay());
            if (display != null) {
                return display;
            }
        }
        return null;
    }

    private static @Nullable String cleanDisplayText(@Nullable String value) {
        String cleaned = cleanText(value);
        return isHumanReadableDisplay(cleaned) ? cleaned : null;
    }

    private static boolean isHumanReadableDisplay(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (Character.isLetter(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable String extractDosageInstruction(List<Dosage> dosages) {
        for (Dosage dosage : dosages) {
            String patientInstruction = cleanText(dosage.getPatientInstruction());
            if (patientInstruction != null) {
                return patientInstruction;
            }
        }
        for (Dosage dosage : dosages) {
            String text = cleanText(dosage.getText());
            if (text != null) {
                return text;
            }
        }
        return null;
    }

    private static @Nullable Instant extractProcedurePerformedAt(Procedure procedure, ZoneId clinicZone) {
        if (procedure.hasPerformedDateTimeType()) {
            return dateTimeToInstant(procedure.getPerformedDateTimeType(), clinicZone);
        }
        if (procedure.hasPerformedPeriod() && procedure.getPerformedPeriod().hasStartElement()) {
            return dateTimeToInstant(procedure.getPerformedPeriod().getStartElement(), clinicZone);
        }
        return null;
    }

    private static @Nullable Instant dateTimeToInstant(@Nullable DateTimeType dateTime, ZoneId clinicZone) {
        if (dateTime == null || dateTime.isEmpty()) {
            return null;
        }
        TemporalPrecisionEnum precision = dateTime.getPrecision();
        if (precision == null || precision == TemporalPrecisionEnum.YEAR || precision == TemporalPrecisionEnum.MONTH) {
            return null;
        }
        if (precision == TemporalPrecisionEnum.DAY) {
            Integer year = dateTime.getYear();
            Integer month = dateTime.getMonth();
            Integer day = dateTime.getDay();
            if (year == null || month == null || day == null) {
                return null;
            }
            return LocalDate.of(year, month + 1, day)
                    .atTime(12, 0)
                    .atZone(clinicZone)
                    .toInstant();
        }
        return toInstant(dateTime.getValue());
    }

    private static List<String> extractConceptDisplayLabels(List<CodeableConcept> concepts) {
        Set<String> labels = new LinkedHashSet<>();
        for (CodeableConcept concept : concepts) {
            String text = cleanText(concept.getText());
            if (text != null) {
                labels.add(text);
                continue;
            }
            for (Coding coding : concept.getCoding()) {
                String display = cleanText(coding.getDisplay());
                if (display != null) {
                    labels.add(display);
                    break;
                }
            }
        }
        return List.copyOf(labels);
    }

    private static @Nullable String extractLocalResourceId(
            @Nullable String reference, String resourceType, URI serverBaseUri) {
        if (reference == null || reference.isBlank()) {
            return null;
        }
        String trimmed = reference.trim();
        if (trimmed.startsWith("#") || trimmed.startsWith("urn:") || trimmed.startsWith("//")) {
            return null;
        }

        String relativePath;
        if (trimmed.contains("://")) {
            URI refUri;
            try {
                refUri = URI.create(trimmed).normalize();
            } catch (IllegalArgumentException ex) {
                return null;
            }
            if (!isSameFhirServerBase(serverBaseUri, refUri)
                    || refUri.getRawQuery() != null
                    || refUri.getRawFragment() != null) {
                return null;
            }
            String basePath = stripTrailingSlashes(serverBaseUri.getPath() == null ? "" : serverBaseUri.getPath());
            String refPath = refUri.getPath() == null ? "" : refUri.getPath();
            String prefix = basePath + "/";
            if (!refPath.startsWith(prefix)) {
                return null;
            }
            relativePath = refPath.substring(prefix.length());
        } else {
            if (trimmed.startsWith("/") || trimmed.indexOf('?') >= 0 || trimmed.indexOf('#') >= 0) {
                return null;
            }
            relativePath = trimmed;
        }

        String[] segments = relativePath.split("/", -1);
        if (segments.length == 2 && resourceType.equals(segments[0])) {
            return cleanText(segments[1]);
        }
        if (segments.length == 4 && resourceType.equals(segments[0]) && "_history".equals(segments[2])) {
            return cleanText(segments[1]);
        }
        return null;
    }

    private static String normalizeCode(@Nullable String code) {
        return code == null ? "" : code.toLowerCase(Locale.ROOT);
    }

    private static @Nullable String firstNonBlank(@Nullable String primary, @Nullable String secondary) {
        return primary != null ? primary : secondary;
    }

    private static List<String> extractConceptLabels(List<CodeableConcept> concepts) {
        Set<String> labels = new LinkedHashSet<>();
        for (CodeableConcept concept : concepts) {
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
            if (!value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
