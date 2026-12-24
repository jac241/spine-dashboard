package edu.jefferson.spine;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point for the MyJeffersonHealth Spine Surgery Dashboard.
 *
 * <p>Combines live Epic FHIR R4 reads with local PostgreSQL persistence for clinical workflows,
 * patient identity linking, and append-only security/clinical auditing.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class SpineDashboardApplication {

    /**
     * Launches the Spring Boot application.
     *
     * @param args command-line arguments passed through to Spring Boot
     */
    public static void main(String[] args) {
        SpringApplication.run(SpineDashboardApplication.class, args);
    }
}
