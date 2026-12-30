package edu.jefferson.spine.observability;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import edu.jefferson.spine.config.EpicOAuth2Config;
import edu.jefferson.spine.config.OutpatientProperties;
import edu.jefferson.spine.fhir.FhirCallScope;
import edu.jefferson.spine.identity.PatientEntity;
import edu.jefferson.spine.identity.PatientRepository;
import edu.jefferson.spine.identity.SpineUserPrincipal;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyModality;
import edu.jefferson.spine.physicaltherapy.PhysicalTherapyReliefOutcome;
import edu.jefferson.spine.support.AbstractWebIntegrationTest;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.SpanData;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * End-to-end integration tests verifying Spring Boot 4 OpenTelemetry tracing, real HTTP
 * {@code traceparent} correlation and parent-child span hierarchy, error redaction on completed
 * spans, omission of concrete {@code http.url} route arguments, Rails-style HTTP request timing
 * logs, allowlisted {@code FhirCallScope} propagation without {@code SecurityContextHolder}, PT
 * manual-session mutation spans, quiet OTLP defaults, and minimal Actuator exposure.
 */
class ObservabilityTracingIntegrationTest extends AbstractWebIntegrationTest {

    private static final String ZERO_TRACE_ID = "00000000000000000000000000000000";
    private static final String ZERO_SPAN_ID = "0000000000000000";
    private static final Pattern TRACE_ID_PATTERN = Pattern.compile("^[0-9a-f]{32}$");
    private static final Pattern SPAN_ID_PATTERN = Pattern.compile("^[0-9a-f]{16}$");
    private static final AttributeKey<String> STAGE_ATTR = AttributeKey.stringKey("stage");
    private static final AttributeKey<String> URI_ATTR = AttributeKey.stringKey("uri");
    private static final AttributeKey<String> HTTP_URL_ATTR = AttributeKey.stringKey("http.url");
    private static final String AUTHORIZED_CLIENTS_ATTR =
            HttpSessionOAuth2AuthorizedClientRepository.class.getName() + ".AUTHORIZED_CLIENTS";

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private JdbcIndexedSessionRepository sessionRepository;

    @Autowired
    private ClientRegistrationRepository clientRegistrationRepository;

    @Autowired
    private Clock clock;

    @Autowired
    private OutpatientProperties outpatientProperties;

    @Autowired
    private FhirCallScope fhirCallScope;

    @Test
    void spineVisitsRequestCorrelatesTraceparentAndRealParentChildSpanHierarchy() throws Exception {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session = persistEpicSession(
                patient, "secret-token-outpatient", Instant.now().plusSeconds(600));
        String expectedTraceId = "4bf92f3577b34da6a3ce929d0e0e4736";
        String externalParentSpanId = "00f067aa0ba902b7";

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("appointment"))
                .willReturn(jsonOk(clinicAppointmentsBundleRelativeTo(clock.instant()))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("surgery"))
                .willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-thorne.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-thorne"))
                .willReturn(jsonOk(loadFixture("fhir/practitioner-role-thorne-bundle.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Practitioner/prac-patel"))
                .willReturn(aResponse().withStatus(404)));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/PractitionerRole"))
                .withQueryParam("practitioner", equalTo("prac-patel"))
                .willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Location/loc-jefferson-spine"))
                .willReturn(jsonOk(loadFixture("fhir/location-jefferson-spine.json"))));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Location/loc-virtual-spine"))
                .willReturn(jsonOk(loadFixture("fhir/location-no-address.json"))));

        try (LogCapture capture = LogCapture.start()) {
            MvcTestResult result = mockMvc.get()
                    .uri("/patient/spine-visits")
                    .header("HX-Request", "true")
                    .header("traceparent", "00-" + expectedTraceId + "-" + externalParentSpanId + "-01")
                    .cookie(session.cookie())
                    .exchange();

            assertThat(result).hasStatusOk();

            List<SpanData> spans = spanRecorder.spans();
            assertThat(spans).isNotEmpty();
            for (SpanData span : spans) {
                assertThat(span.getTraceId()).isEqualTo(expectedTraceId);
            }

            SpanData httpServerSpan = requireServerSpan(spans, "/patient/spine-visits");
            assertThat(httpServerSpan.getParentSpanId()).isEqualTo(externalParentSpanId);

            SpanData securedSpan = requireSpan(spans, "secured request");
            assertThat(securedSpan.getParentSpanId()).isEqualTo(httpServerSpan.getSpanId());

            SpanData serviceSpan = requireSpan(spans, "OutpatientCareService#loadSchedule");
            assertThat(serviceSpan.getParentSpanId()).isEqualTo(securedSpan.getSpanId());

            SpanData apptStageSpan = requireStageSpan(spans, "outpatient-appointments");
            SpanData pracStageSpan = requireStageSpan(spans, "practitioners");
            SpanData locStageSpan = requireStageSpan(spans, "locations");
            assertThat(apptStageSpan.getParentSpanId()).isEqualTo(serviceSpan.getSpanId());
            assertThat(pracStageSpan.getParentSpanId()).isEqualTo(serviceSpan.getSpanId());
            assertThat(locStageSpan.getParentSpanId()).isEqualTo(serviceSpan.getSpanId());

            assertAllParentedBy(spans, "HapiFhirOutpatientGateway#fetchAppointments", apptStageSpan.getSpanId());
            assertAllParentedBy(spans, "HapiFhirOutpatientGateway#fetchPractitioner", pracStageSpan.getSpanId());
            assertAllParentedBy(spans, "HapiFhirOutpatientGateway#fetchPractitionerRoles", pracStageSpan.getSpanId());
            assertAllParentedBy(spans, "HapiFhirOutpatientGateway#fetchLocation", locStageSpan.getSpanId());

            assertThat(capture.httpTimingEvents()).anySatisfy(event -> {
                assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
                assertThat(event.getFormattedMessage()).matches("Completed 200 OK GET /patient/spine-visits in \\d+ms");
                assertThat(event.getMDCPropertyMap())
                        .containsEntry("traceId", expectedTraceId)
                        .containsEntry("spanId", httpServerSpan.getSpanId());
            });

            assertNoOtlpErrors(capture.rootEvents());
            String fhirPatientId = patient.fhirPatientId();
            assertThat(fhirPatientId).isNotNull();
            assertNoPhiInTimingEvents(capture.timingEvents(), "secret-token-outpatient", fhirPatientId, "Elena Vance");
        }
    }

    @Test
    void physicalTherapySummaryExercisesFiveArgFetchAppointmentsOverloadUnderOneTrace() {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session =
                persistEpicSession(patient, "secret-token-pt", Instant.now().plusSeconds(600));

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("appointment"))
                .willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest")).willReturn(jsonOk(emptyBundle())));

        try (LogCapture capture = LogCapture.start()) {
            MvcTestResult result = mockMvc.get()
                    .uri("/patient/physical-therapy/summary")
                    .header("HX-Request", "true")
                    .cookie(session.cookie())
                    .exchange();

            assertThat(result).hasStatusOk();

            List<SpanData> spans = spanRecorder.spans();
            SpanData httpServerSpan = requireServerSpan(spans, "/patient/physical-therapy/summary");
            SpanData securedSpan = requireSpan(spans, "secured request");
            SpanData serviceSpan = requireSpan(spans, "PhysicalTherapyService#loadSummary");
            SpanData stageSpan = requireStageSpan(spans, "appointments-appointment");
            assertThat(securedSpan.getParentSpanId()).isEqualTo(httpServerSpan.getSpanId());
            assertThat(serviceSpan.getParentSpanId()).isEqualTo(securedSpan.getSpanId());
            assertThat(stageSpan.getParentSpanId()).isEqualTo(serviceSpan.getSpanId());
            assertAllParentedBy(spans, "HapiFhirOutpatientGateway#fetchAppointments", stageSpan.getSpanId());

            Set<String> traceIds = spans.stream().map(SpanData::getTraceId).collect(Collectors.toSet());
            assertThat(traceIds).hasSize(1);
            assertThat(traceIds.iterator().next()).isNotEqualTo(ZERO_TRACE_ID).matches(TRACE_ID_PATTERN);
            assertNoOtlpErrors(capture.rootEvents());
        }
    }

    @Test
    void manualSessionCreationEmitsServiceStageAndGatewaySpansUnderOneTrace() {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session = persistEpicSession(
                patient, "secret-token-pt-create", Instant.now().plusSeconds(600));
        LocalDate visitDate = LocalDate.ofInstant(clock.instant(), outpatientProperties.clinicTimezone());

        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                .withQueryParam("service-category", equalTo("appointment"))
                .willReturn(jsonOk(emptyBundle())));
        WIRE_MOCK.stubFor(get(urlPathEqualTo("/epic/FHIR/R4/ServiceRequest")).willReturn(jsonOk(emptyBundle())));

        MvcTestResult result = mockMvc.post()
                .uri("/patient/physical-therapy/sessions")
                .header("HX-Request", "true")
                .with(csrf())
                .cookie(session.cookie())
                .param("visitDate", visitDate.toString())
                .param("modality", PhysicalTherapyModality.MCKENZIE_EXTENSION_CORE.name())
                .param("clinicName", "Jefferson Physical Therapy")
                .param("reliefOutcome", PhysicalTherapyReliefOutcome.IMPROVED.name())
                .param("reliefPercent", "40")
                .exchange();

        assertThat(result).hasStatusOk();

        List<SpanData> spans = spanRecorder.spans();
        SpanData httpServerSpan = requireServerSpan(spans, "/patient/physical-therapy/sessions");
        SpanData securedSpan = requireSpan(spans, "secured request");
        SpanData mutationSpan = requireSpan(spans, "PhysicalTherapyService#createManualSession");
        SpanData stageSpan = requireStageSpan(spans, "appointments-appointment");
        assertThat(securedSpan.getParentSpanId()).isEqualTo(httpServerSpan.getSpanId());
        assertThat(mutationSpan.getParentSpanId()).isEqualTo(securedSpan.getSpanId());
        assertThat(stageSpan.getParentSpanId()).isEqualTo(mutationSpan.getSpanId());
        assertAllParentedBy(spans, "HapiFhirOutpatientGateway#fetchAppointments", stageSpan.getSpanId());
    }

    @Test
    void upstreamFhirFailureRedactsBothTimingLogsAndCompletedOpenTelemetrySpans() {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session = persistEpicSession(
                patient, "super-secret-bearer-token-xyz", Instant.now().plusSeconds(600));

        WIRE_MOCK.stubFor(
                get(urlPathEqualTo("/epic/FHIR/R4/Appointment"))
                        .willReturn(
                                aResponse()
                                        .withStatus(500)
                                        .withHeader("Content-Type", "application/fhir+json")
                                        .withBody(
                                                "{\"resourceType\":\"OperationOutcome\",\"text\":\"PHI Elena Vance MRN-SECRET-777\"}")));

        try (LogCapture capture = LogCapture.start()) {
            MvcTestResult result = mockMvc.get()
                    .uri("/patient/spine-visits")
                    .header("HX-Request", "true")
                    .cookie(session.cookie())
                    .exchange();

            assertThat(result)
                    .hasStatusOk()
                    .bodyText()
                    .doesNotContain("super-secret-bearer-token-xyz", "MRN-SECRET-777", "OperationOutcome");

            List<ILoggingEvent> warnEvents = capture.timingEvents().stream()
                    .filter(event -> event.getLevel() == Level.WARN)
                    .toList();
            assertThat(warnEvents)
                    .anyMatch(event -> {
                        String msg = event.getFormattedMessage();
                        return msg.contains("span=spine.outpatient.load-schedule")
                                && msg.contains("outcome=error")
                                && msg.contains("durationMs=")
                                && msg.contains("error=FhirDataUnavailableException");
                    })
                    .anyMatch(event -> {
                        String msg = event.getFormattedMessage();
                        return msg.contains("span=spine.fhir.stage")
                                && msg.contains("stage=outpatient-appointments")
                                && msg.contains("outcome=error")
                                && msg.contains("durationMs=");
                    });

            String fhirPatientId = patient.fhirPatientId();
            assertThat(fhirPatientId).isNotNull();
            String[] forbidden = {
                "super-secret-bearer-token-xyz", fhirPatientId, "Elena Vance", "MRN-SECRET-777", "OperationOutcome"
            };
            assertNoPhiInTimingEvents(capture.timingEvents(), forbidden);

            List<SpanData> spans = spanRecorder.spans();
            SpanData serviceSpan = requireSpan(spans, "OutpatientCareService#loadSchedule");
            SpanData stageSpan = requireStageSpan(spans, "outpatient-appointments");
            assertThat(serviceSpan.getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
            assertThat(serviceSpan.getStatus().getDescription()).isEqualTo("FhirDataUnavailableException");
            assertThat(stageSpan.getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
            assertThat(stageSpan.getStatus().getDescription()).isEqualTo("FhirDataUnavailableException");

            assertThat(spans)
                    .anyMatch(span -> span.getName().equals("HapiFhirOutpatientGateway#fetchAppointments")
                            && span.getStatus().getStatusCode() == StatusCode.ERROR
                            && "InternalErrorException".equals(span.getStatus().getDescription()));
            assertNoPhiInSpans(spans, forbidden);
            assertNoOtlpErrors(capture.rootEvents());
        }
    }

    @Test
    void httpServerSpansAndTimingLogsOmitConcretePathArguments() {
        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session = persistEpicSession(
                patient, "secret-token-http-url", Instant.now().plusSeconds(600));
        UUID missingSessionId = UUID.randomUUID();

        try (LogCapture capture = LogCapture.start()) {
            MvcTestResult notFound = mockMvc.get()
                    .uri("/patient/physical-therapy/sessions/{id}/edit", missingSessionId)
                    .header("HX-Request", "true")
                    .cookie(session.cookie())
                    .exchange();
            assertThat(notFound).hasStatus(404);

            MvcTestResult unprocessable = mockMvc.post()
                    .uri("/patient/physical-therapy/sessions")
                    .header("HX-Request", "true")
                    .with(csrf())
                    .cookie(session.cookie())
                    .param("visitDate", "not-a-date")
                    .exchange();
            assertThat(unprocessable).hasStatus(422);

            List<SpanData> serverSpans = spanRecorder.spans().stream()
                    .filter(span -> span.getKind() == SpanKind.SERVER)
                    .toList();
            assertThat(serverSpans).hasSizeGreaterThanOrEqualTo(2);
            for (SpanData serverSpan : serverSpans) {
                assertThat(serverSpan.getAttributes().get(HTTP_URL_ATTR)).isNull();
                assertNoPhiInSpans(List.of(serverSpan), missingSessionId.toString(), "not-a-date");
            }
            assertThat(serverSpans)
                    .anyMatch(span -> "/patient/physical-therapy/sessions/{sessionId}/edit"
                            .equals(span.getAttributes().get(URI_ATTR)))
                    .anyMatch(span -> "/patient/physical-therapy/sessions"
                            .equals(span.getAttributes().get(URI_ATTR)));

            assertThat(capture.httpTimingEvents())
                    .anyMatch(
                            event -> event.getFormattedMessage()
                                    .matches(
                                            "Completed 404 NOT_FOUND GET /patient/physical-therapy/sessions/\\{sessionId\\}/edit in \\d+ms"))
                    .anyMatch(
                            event -> event.getFormattedMessage()
                                    .matches(
                                            "Completed 422 UNPROCESSABLE_CONTENT POST /patient/physical-therapy/sessions in \\d+ms"))
                    .noneMatch(event -> event.getFormattedMessage().contains(missingSessionId.toString()));
        }
    }

    @Test
    void productionFhirCallScopeDoesNotPropagateSecurityContextHolderIntoVirtualThreads() {
        Authentication callerAuth =
                UsernamePasswordAuthenticationToken.authenticated("caller-principal", "n/a", List.of());
        SecurityContext callerContext = new SecurityContextImpl(callerAuth);
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContextHolder.setContext(callerContext);
        try {
            record SubtaskState(
                    @Nullable Authentication auth, @Nullable String traceId) {}

            SubtaskState observed = fhirCallScope.run("security-isolation-check", scope -> {
                var task = scope.fork(() ->
                        new SubtaskState(SecurityContextHolder.getContext().getAuthentication(), MDC.get("traceId")));
                scope.join();
                return task.get();
            });

            SpanData stageSpan = requireStageSpan(spanRecorder.spans(), "security-isolation-check");
            assertThat(observed.auth()).isNull();
            assertThat(observed.traceId()).isEqualTo(stageSpan.getTraceId()).matches(TRACE_ID_PATTERN);
            assertThat(SecurityContextHolder.getContext().getAuthentication()).isSameAs(callerAuth);
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    @Test
    void actuatorExposesHealthOnlyAndOtherEndpointsRemainClosed() {
        assertThat(mockMvc.get().uri("/actuator/health"))
                .hasStatusOk()
                .bodyText()
                .contains("\"status\":\"UP\"");

        assertThat(mockMvc.get().uri("/actuator/metrics")).hasStatus3xxRedirection();
        assertThat(mockMvc.get().uri("/actuator/prometheus")).hasStatus3xxRedirection();

        SpineUserPrincipal patient = persistedEpicPatient("Elena Vance");
        PersistedEpicSession session = persistEpicSession(
                patient, "actuator-check-token", Instant.now().plusSeconds(600));
        assertThat(mockMvc.get().uri("/actuator/metrics").cookie(session.cookie()))
                .hasStatus(404);
        assertThat(mockMvc.get().uri("/actuator/prometheus").cookie(session.cookie()))
                .hasStatus(404);
    }

    private static SpanData requireServerSpan(List<SpanData> spans, String expectedUri) {
        return spans.stream()
                .filter(span -> span.getKind() == SpanKind.SERVER
                        && expectedUri.equals(span.getAttributes().get(URI_ATTR)))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "Missing SERVER span for uri=" + expectedUri + " in: " + summarizeSpans(spans)));
    }

    private static SpanData requireSpan(List<SpanData> spans, String expectedName) {
        return spans.stream()
                .filter(span -> expectedName.equals(span.getName()))
                .findFirst()
                .orElseThrow(() ->
                        new AssertionError("Missing span named " + expectedName + " in: " + summarizeSpans(spans)));
    }

    private static SpanData requireStageSpan(List<SpanData> spans, String stageName) {
        return spans.stream()
                .filter(span -> "spine.fhir.stage".equals(span.getName())
                        && stageName.equals(span.getAttributes().get(STAGE_ATTR)))
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "Missing spine.fhir.stage span for stage=" + stageName + " in: " + summarizeSpans(spans)));
    }

    private static void assertAllParentedBy(List<SpanData> spans, String spanName, String expectedParentSpanId) {
        List<SpanData> matching =
                spans.stream().filter(span -> spanName.equals(span.getName())).toList();
        assertThat(matching)
                .as("Expected at least one span named %s in %s", spanName, summarizeSpans(spans))
                .isNotEmpty();
        for (SpanData span : matching) {
            assertThat(span.getParentSpanId()).isEqualTo(expectedParentSpanId);
            assertThat(span.getSpanId()).isNotEqualTo(ZERO_SPAN_ID).matches(SPAN_ID_PATTERN);
        }
    }

    private static List<String> summarizeSpans(List<SpanData> spans) {
        return spans.stream()
                .map(span -> span.getName()
                        + "(kind="
                        + span.getKind()
                        + ",spanId="
                        + span.getSpanId()
                        + ",parent="
                        + span.getParentSpanId()
                        + ",uri="
                        + span.getAttributes().get(URI_ATTR)
                        + ",stage="
                        + span.getAttributes().get(STAGE_ATTR)
                        + ")")
                .toList();
    }

    private static void assertNoPhiInSpans(List<SpanData> spans, String... forbiddenValues) {
        for (SpanData span : spans) {
            String statusDescription = span.getStatus().getDescription();
            for (String forbidden : forbiddenValues) {
                assertThat(statusDescription).doesNotContain(forbidden);
            }
            assertAttributesClean(span.getAttributes(), forbiddenValues);
            for (EventData event : span.getEvents()) {
                for (String forbidden : forbiddenValues) {
                    assertThat(event.getName()).doesNotContain(forbidden);
                }
                assertAttributesClean(event.getAttributes(), forbiddenValues);
            }
        }
    }

    private static void assertAttributesClean(Attributes attributes, String... forbiddenValues) {
        attributes.forEach((key, value) -> {
            String rendered = String.valueOf(value);
            for (String forbidden : forbiddenValues) {
                assertThat(rendered)
                        .as("Attribute %s must not contain sensitive value", key.getKey())
                        .doesNotContain(forbidden);
            }
        });
    }

    private static void assertNoOtlpErrors(List<ILoggingEvent> events) {
        assertThat(events).noneMatch(event -> {
            String msg = event.getFormattedMessage();
            return msg.contains("localhost:4318")
                    || msg.contains("ConnectException")
                    || msg.contains("Failed to export");
        });
    }

    private static void assertNoPhiInTimingEvents(List<ILoggingEvent> events, String... forbiddenValues) {
        for (ILoggingEvent event : events) {
            String msg = event.getFormattedMessage();
            for (String forbidden : forbiddenValues) {
                assertThat(msg).doesNotContain(forbidden);
            }
            assertThat(event.getThrowableProxy()).isNull();
        }
    }

    private static String clinicAppointmentsBundleRelativeTo(Instant now) {
        Instant bookedStart = now.plus(Duration.ofDays(3));
        Instant bookedEnd = bookedStart.plus(Duration.ofMinutes(30));
        Instant telehealthStart = now.plus(Duration.ofDays(7));
        Instant telehealthEnd = telehealthStart.plus(Duration.ofMinutes(30));
        return """
                {
                  "resourceType": "Bundle",
                  "type": "searchset",
                  "entry": [
                    {
                      "resource": {
                        "resourceType": "Appointment",
                        "id": "appt-spine-booked",
                        "status": "booked",
                        "serviceCategory": [{"coding": [{"code": "appointment", "display": "Appointment"}], "text": "Clinic Visit"}],
                        "serviceType": [{"text": "Spine Consultation"}],
                        "specialty": [{"text": "Orthopedic Spine"}],
                        "description": "Spine Follow-Up Visit",
                        "start": "%s",
                        "end": "%s",
                        "participant": [
                          {"actor": {"reference": "Practitioner/prac-thorne", "display": "Dr. Marcus Thorne, MD"}, "status": "accepted"},
                          {"actor": {"reference": "Location/loc-jefferson-spine", "display": "Jefferson Spine Clinic"}, "status": "accepted"}
                        ]
                      }
                    },
                    {
                      "resource": {
                        "resourceType": "Appointment",
                        "id": "appt-spine-telehealth",
                        "status": "booked",
                        "serviceCategory": [{"text": "Appointment"}],
                        "serviceType": [{"text": "Spine Telehealth Follow-Up"}],
                        "appointmentType": {"coding": [{"code": "VIDEO", "display": "Video Visit"}], "text": "Video Visit"},
                        "description": "Virtual Spine Post-Imaging Review",
                        "start": "%s",
                        "end": "%s",
                        "participant": [
                          {"actor": {"reference": "Practitioner/prac-patel", "display": "Maya Patel, PA-C"}, "status": "accepted"},
                          {"actor": {"reference": "Location/loc-virtual-spine", "display": "Jefferson Video Visit - Spine"}, "status": "accepted"}
                        ]
                      }
                    }
                  ]
                }
                """.formatted(bookedStart, bookedEnd, telehealthStart, telehealthEnd);
    }

    private SpineUserPrincipal persistedEpicPatient(String name) {
        String fhirId = "fhir-obs-" + UUID.randomUUID();
        PatientEntity entity = patientRepository.saveAndFlush(
                new PatientEntity(fhirId, "urn:oid:test", "MRN-" + UUID.randomUUID(), name));
        OidcIdToken idToken = OidcIdToken.withTokenValue("secret-raw-id-token")
                .subject("sub-" + entity.getId())
                .claim("iss", WIRE_MOCK.baseUrl() + "/oauth2")
                .build();
        return SpineUserPrincipal.forEpicPatient(
                entity.getId(),
                fhirId,
                WIRE_MOCK.baseUrl() + "/oauth2",
                "sub-" + entity.getId(),
                "Patient/" + fhirId,
                name,
                idToken,
                null,
                Map.of("sub", "sub-" + entity.getId()));
    }

    private PersistedEpicSession persistEpicSession(SpineUserPrincipal patient, String tokenValue, Instant expiresAt) {
        ClientRegistration reg =
                clientRegistrationRepository.findByRegistrationId(EpicOAuth2Config.EPIC_REGISTRATION_ID);
        assertThat(reg).isNotNull();
        OAuth2AuthenticationToken authToken =
                new OAuth2AuthenticationToken(patient, patient.getAuthorities(), EpicOAuth2Config.EPIC_REGISTRATION_ID);
        OAuth2AccessToken accessToken = new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER, tokenValue, expiresAt.minusSeconds(300), expiresAt);
        Map<String, OAuth2AuthorizedClient> authorizedClients = new HashMap<>();
        authorizedClients.put(
                EpicOAuth2Config.EPIC_REGISTRATION_ID, new OAuth2AuthorizedClient(reg, patient.getName(), accessToken));

        String sessionId = saveSession(sessionRepository, authToken, authorizedClients);
        Cookie cookie = new Cookie(
                "JSESSIONID", Base64.getEncoder().encodeToString(sessionId.getBytes(StandardCharsets.UTF_8)));
        return new PersistedEpicSession(cookie);
    }

    private static <S extends Session> String saveSession(
            SessionRepository<S> repository,
            OAuth2AuthenticationToken authToken,
            Map<String, OAuth2AuthorizedClient> authorizedClients) {
        S session = repository.createSession();
        session.setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(authToken));
        session.setAttribute(AUTHORIZED_CLIENTS_ATTR, authorizedClients);
        repository.save(session);
        return session.getId();
    }

    private record PersistedEpicSession(Cookie cookie) {}

    private static String emptyBundle() {
        return "{\"resourceType\":\"Bundle\",\"type\":\"searchset\",\"entry\":[]}";
    }

    private static String loadFixture(String path) throws IOException {
        return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder jsonOk(String body) {
        return aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/fhir+json")
                .withBody(body);
    }

    private static final class LogCapture implements AutoCloseable {

        private final Logger handlerLogger;
        private final @Nullable Level previousHandlerLevel;
        private final ListAppender<ILoggingEvent> handlerAppender;
        private final Logger httpTimingLogger;
        private final @Nullable Level previousHttpTimingLevel;
        private final ListAppender<ILoggingEvent> httpTimingAppender;
        private final Logger rootLogger;
        private final ListAppender<ILoggingEvent> rootAppender;

        private LogCapture(
                Logger handlerLogger,
                @Nullable Level previousHandlerLevel,
                ListAppender<ILoggingEvent> handlerAppender,
                Logger httpTimingLogger,
                @Nullable Level previousHttpTimingLevel,
                ListAppender<ILoggingEvent> httpTimingAppender,
                Logger rootLogger,
                ListAppender<ILoggingEvent> rootAppender) {
            this.handlerLogger = handlerLogger;
            this.previousHandlerLevel = previousHandlerLevel;
            this.handlerAppender = handlerAppender;
            this.httpTimingLogger = httpTimingLogger;
            this.previousHttpTimingLevel = previousHttpTimingLevel;
            this.httpTimingAppender = httpTimingAppender;
            this.rootLogger = rootLogger;
            this.rootAppender = rootAppender;
        }

        static LogCapture start() {
            Logger handlerLogger = (Logger) LoggerFactory.getLogger(SpineTimingObservationHandler.class);
            @Nullable Level previousHandlerLevel = handlerLogger.getLevel();
            ListAppender<ILoggingEvent> handlerAppender = new ListAppender<>();
            handlerAppender.start();
            handlerLogger.addAppender(handlerAppender);
            handlerLogger.setLevel(Level.DEBUG);

            Logger httpTimingLogger = (Logger) LoggerFactory.getLogger(HttpRequestTimingObservationHandler.class);
            @Nullable Level previousHttpTimingLevel = httpTimingLogger.getLevel();
            ListAppender<ILoggingEvent> httpTimingAppender = new ListAppender<>();
            httpTimingAppender.start();
            httpTimingLogger.addAppender(httpTimingAppender);
            httpTimingLogger.setLevel(Level.DEBUG);

            Logger rootLogger = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
            ListAppender<ILoggingEvent> rootAppender = new ListAppender<>();
            rootAppender.start();
            rootLogger.addAppender(rootAppender);

            return new LogCapture(
                    handlerLogger,
                    previousHandlerLevel,
                    handlerAppender,
                    httpTimingLogger,
                    previousHttpTimingLevel,
                    httpTimingAppender,
                    rootLogger,
                    rootAppender);
        }

        List<ILoggingEvent> timingEvents() {
            return List.copyOf(handlerAppender.list);
        }

        List<ILoggingEvent> httpTimingEvents() {
            return List.copyOf(httpTimingAppender.list);
        }

        List<ILoggingEvent> rootEvents() {
            return List.copyOf(rootAppender.list);
        }

        @Override
        public void close() {
            handlerLogger.detachAppender(handlerAppender);
            handlerLogger.setLevel(previousHandlerLevel);
            httpTimingLogger.detachAppender(httpTimingAppender);
            httpTimingLogger.setLevel(previousHttpTimingLevel);
            rootLogger.detachAppender(rootAppender);
        }
    }
}
