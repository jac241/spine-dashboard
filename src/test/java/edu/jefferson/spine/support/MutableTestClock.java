package edu.jefferson.spine.support;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe mutable {@link Clock} registered as {@code @Primary} in
 * {@link TestcontainersConfiguration} so integration tests can fix or advance time deterministically
 * while sharing a single cached Spring {@code ApplicationContext}.
 */
public final class MutableTestClock extends Clock {

    private final AtomicReference<Clock> delegate = new AtomicReference<>(Clock.systemUTC());

    /**
     * Fixes this clock at {@code instant} in UTC.
     *
     * @param instant fixed point in time
     */
    public void fixAt(Instant instant) {
        Objects.requireNonNull(instant, "instant");
        delegate.set(Clock.fixed(instant, ZoneOffset.UTC));
    }

    /**
     * Replaces the underlying delegate clock.
     *
     * @param clock delegate clock
     */
    public void setClock(Clock clock) {
        delegate.set(Objects.requireNonNull(clock, "clock"));
    }

    /** Resets this clock back to {@link Clock#systemUTC()}. */
    public void resetToSystemUtc() {
        delegate.set(Clock.systemUTC());
    }

    @Override
    public ZoneId getZone() {
        return delegate.get().getZone();
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return delegate.get().withZone(zone);
    }

    @Override
    public Instant instant() {
        return delegate.get().instant();
    }
}
