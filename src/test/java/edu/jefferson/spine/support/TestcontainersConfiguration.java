package edu.jefferson.spine.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Shared Testcontainers PostgreSQL configuration reused across the cached Spring test context.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer("postgres:17-alpine");
    }

    @Bean
    RecordingSpanProcessor recordingSpanProcessor() {
        return new RecordingSpanProcessor();
    }

    @Bean
    @Primary
    MutableTestClock testClock() {
        return new MutableTestClock();
    }
}
