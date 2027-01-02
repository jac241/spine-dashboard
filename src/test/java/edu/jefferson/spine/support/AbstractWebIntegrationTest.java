package edu.jefferson.spine.support;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

import com.github.tomakehurst.wiremock.WireMockServer;
import edu.jefferson.spine.fhir.DemoFhirSeeder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * Shared cached integration test base using Testcontainers PostgreSQL, dual-path WireMock
 * ({@code /epic/FHIR/R4} and {@code /demo/FHIR/R4}), {@link MutableTestClock}, and
 * {@link MockMvcTester}.
 *
 * <p>Avoids per-class {@code @MockitoBean} definitions so a single Spring context is reused across
 * request, repository, and service integration tests while truncating tables and resetting seeder
 * and clock state before each test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "spine.demo.auto-seed=false")
public abstract class AbstractWebIntegrationTest {

    protected static final WireMockServer WIRE_MOCK = createAndStartWireMock();

    @Autowired
    protected MockMvcTester mockMvc;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    protected RecordingSpanProcessor spanRecorder;

    @Autowired
    protected MutableTestClock testClock;

    @Autowired
    private ObjectProvider<DemoFhirSeeder> demoFhirSeederProvider;

    private static WireMockServer createAndStartWireMock() {
        WireMockServer server = new WireMockServer(wireMockConfig().dynamicPort());
        server.start();
        return server;
    }

    @DynamicPropertySource
    static void configureExternalEndpoints(DynamicPropertyRegistry registry) {
        registry.add("spine.fhir.base-url", () -> WIRE_MOCK.baseUrl() + "/epic/FHIR/R4");
        registry.add("spine.demo.fhir-base-url", () -> WIRE_MOCK.baseUrl() + "/demo/FHIR/R4");
        registry.add("spine.epic.client-id", () -> "test-epic-client-id");
        registry.add("spine.epic.client-secret", () -> "test-epic-client-secret");
        registry.add("spine.epic.authorization-uri", () -> WIRE_MOCK.baseUrl() + "/oauth2/authorize");
        registry.add("spine.epic.token-uri", () -> WIRE_MOCK.baseUrl() + "/oauth2/token");
        registry.add("spine.epic.jwk-set-uri", () -> WIRE_MOCK.baseUrl() + "/oauth2/.well-known/jwks.json");
        registry.add("spine.epic.issuer-uri", () -> WIRE_MOCK.baseUrl() + "/oauth2");
    }

    @BeforeEach
    void resetState() {
        WIRE_MOCK.resetAll();
        spanRecorder.clear();
        testClock.resetToSystemUtc();
        demoFhirSeederProvider.ifAvailable(DemoFhirSeeder::markUnseeded);
        jdbcTemplate.execute(
                "TRUNCATE TABLE spring_session_attributes, spring_session, pain_management_manual_procedures, pain_management_manual_visits, physical_therapy_epic_session_ratings, physical_therapy_manual_sessions, audit_events, patients CASCADE");
    }

    @AfterEach
    void resetClockAfterEach() {
        testClock.resetToSystemUtc();
    }
}
