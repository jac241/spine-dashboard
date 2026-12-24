package edu.jefferson.spine.config;

import jakarta.annotation.PostConstruct;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * Enforces orthogonal profile safety at startup by failing fast if {@code mock} is active without
 * {@code dev}.
 *
 * <p><strong>Data Provenance:</strong> Inspects Spring runtime {@link Environment} profiles only.
 */
@Component
public class ProfileSafetyValidator {

    private final Environment environment;

    public ProfileSafetyValidator(Environment environment) {
        this.environment = environment;
    }

    /**
     * Validates that the {@code mock} auth/FHIR profile is never active outside {@code dev}.
     *
     * @throws IllegalStateException if {@code mock} is active without {@code dev}
     */
    @PostConstruct
    public void validate() {
        boolean mockActive = environment.acceptsProfiles(Profiles.of("mock"));
        boolean devActive = environment.acceptsProfiles(Profiles.of("dev"));
        if (mockActive && !devActive) {
            throw new IllegalStateException(
                    "Invalid Spring profile combination: 'mock' profile may only be activated alongside 'dev'.");
        }
    }
}
