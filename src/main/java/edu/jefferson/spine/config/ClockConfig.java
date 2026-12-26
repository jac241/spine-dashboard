package edu.jefferson.spine.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Provides an injectable UTC {@link Clock} bean so appointment time-window evaluation and clinic
 * timezone formatting remain deterministic under unit and integration tests.
 *
 * <p><strong>Data Provenance:</strong> Local system UTC clock infrastructure; stores and fetches
 * no patient data.
 */
@Configuration
public class ClockConfig {

    /**
     * Exposes the application-wide UTC {@link Clock}.
     *
     * @return {@link Clock#systemUTC()}
     */
    @Bean
    public Clock systemClock() {
        return Clock.systemUTC();
    }
}
