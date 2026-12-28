package edu.jefferson.spine.fhir;

import ca.uhn.fhir.rest.server.exceptions.BaseServerResponseException;
import edu.jefferson.spine.config.DemoProperties;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.hl7.fhir.r4.model.Bundle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Lazily seeds the loopback HAPI FHIR R4 demo server once with zero background threads or
 * {@code @Scheduled} polling loops.
 *
 * <p><strong>Data Provenance:</strong> Executes the atomic synthetic transaction bundle produced by
 * {@link DemoFhirSeedBundleBuilder} against {@code spine.demo.fhir-base-url} via
 * {@link FhirClientFactory#newDemoSeedClient()} (no {@code Authorization} header). Absent from the
 * Spring context when {@code spine.demo.enabled=false}. Logs contain structural entry counts,
 * HTTP status codes, error class names, and timings only — never URLs, PHI, or stack traces.
 */
@Component
@ConditionalOnProperty(name = "spine.demo.enabled", havingValue = "true", matchIfMissing = true)
public class DemoFhirSeeder {

    private static final Logger log = LoggerFactory.getLogger(DemoFhirSeeder.class);

    private final DemoProperties demoProperties;
    private final FhirClientFactory fhirClientFactory;
    private final DemoFhirSeedBundleBuilder bundleBuilder;
    private final AtomicBoolean seeded = new AtomicBoolean(false);

    /**
     * Creates the lazy demo FHIR seeder.
     *
     * @param demoProperties demo mode configuration controlling {@code autoSeed}
     * @param fhirClientFactory factory providing the short-timeout unauthenticated seed client
     * @param bundleBuilder builder producing the idempotent multi-specialty transaction bundle
     */
    public DemoFhirSeeder(
            DemoProperties demoProperties,
            FhirClientFactory fhirClientFactory,
            DemoFhirSeedBundleBuilder bundleBuilder) {
        this.demoProperties = demoProperties;
        this.fhirClientFactory = fhirClientFactory;
        this.bundleBuilder = bundleBuilder;
    }

    /**
     * Returns whether the demo HAPI FHIR R4 server has been seeded successfully since startup (or
     * since the last {@link #markUnseeded()} reset).
     *
     * @return {@code true} if already seeded
     */
    public boolean isSeeded() {
        return seeded.get();
    }

    /**
     * Resets the seeded flag so the next {@link #ensureSeeded()} call re-sends the idempotent
     * transaction bundle (for example, after an ephemeral HAPI container restart).
     */
    public void markUnseeded() {
        seeded.set(false);
    }

    /**
     * Lazily seeds the demo HAPI FHIR R4 server on first use when
     * {@code spine.demo.auto-seed=true}.
     *
     * <p><strong>Preconditions:</strong> Registered only when {@code spine.demo.enabled=true}.
     * Synchronized to prevent duplicate concurrent transaction uploads while keeping steady-state
     * calls allocation- and network-free once {@link #isSeeded()} is {@code true}.
     *
     * @return {@code true} if {@code spine.demo.auto-seed=false}, already seeded, or seeding
     *     succeeded; {@code false} if the demo HAPI server is still starting or unreachable
     */
    public synchronized boolean ensureSeeded() {
        if (!demoProperties.autoSeed()) {
            return true;
        }
        if (seeded.get()) {
            return true;
        }

        long startNanos = System.nanoTime();
        Bundle bundle = bundleBuilder.build();
        try {
            fhirClientFactory
                    .newDemoSeedClient()
                    .transaction()
                    .withBundle(bundle)
                    .execute();
            seeded.set(true);
            log.info(
                    "Demo FHIR seed completed: entries={}, durationMs={}",
                    bundle.getEntry().size(),
                    elapsedMs(startNanos));
            return true;
        } catch (RuntimeException ex) {
            log.warn("Demo FHIR seed unavailable: {}, durationMs={}", failureSummary(ex), elapsedMs(startNanos));
            return false;
        }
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
}
