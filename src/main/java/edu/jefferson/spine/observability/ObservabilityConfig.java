package edu.jefferson.spine.observability;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.aop.ObservedAspect;
import io.micrometer.observation.transport.ReceiverContext;
import io.micrometer.observation.transport.SenderContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.handler.DefaultTracingObservationHandler;
import io.micrometer.tracing.handler.PropagatingReceiverTracingObservationHandler;
import io.micrometer.tracing.handler.PropagatingSenderTracingObservationHandler;
import io.micrometer.tracing.propagation.Propagator;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.micrometer.tracing.autoconfigure.MicrometerTracingAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.server.observation.ServerRequestObservationConvention;

/**
 * Registers Micrometer AOP support, PHI-safe HTTP server observation conventions, and
 * error-redacting tracing handlers so spans never record raw exception messages, upstream
 * {@code OperationOutcome} payloads, concrete request URLs, or PHI.
 *
 * <p><strong>Data Provenance:</strong> Pure observability infrastructure configuration; stores,
 * reads, and transmits no clinical data, PHI, or database state.
 */
@Configuration
public class ObservabilityConfig {

    /**
     * Exposes the Spring AOP {@link ObservedAspect} bound to the application's
     * {@link ObservationRegistry}.
     *
     * <p><strong>Preconditions:</strong> Requires {@code spring-boot-starter-aspectj} so Spring
     * proxies intercept {@code @Observed} methods on managed beans.
     *
     * @param observationRegistry auto-configured Micrometer {@link ObservationRegistry}
     * @return configured {@link ObservedAspect} bean
     */
    @Bean
    public ObservedAspect observedAspect(ObservationRegistry observationRegistry) {
        return new ObservedAspect(observationRegistry);
    }

    /**
     * Replaces Spring Boot's default server HTTP observation convention so high-cardinality
     * {@code http.url} values (containing concrete path IDs or query strings) are omitted while
     * templated low-cardinality {@code uri} attributes are preserved.
     *
     * @return PHI-safe {@link ServerRequestObservationConvention}
     */
    @Bean
    public ServerRequestObservationConvention serverRequestObservationConvention() {
        return new PhiSafeServerRequestObservationConvention();
    }

    /**
     * Replaces Spring Boot's default {@link DefaultTracingObservationHandler} so recorded span
     * errors carry only a {@link RedactedSpanException} (simple class name, no message details,
     * no cause chain, and no stack trace) while keeping the original exception intact on
     * {@link Observation.Context}.
     *
     * @param tracer auto-configured Micrometer {@link Tracer}
     * @return error-redacting {@link DefaultTracingObservationHandler}
     */
    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    public DefaultTracingObservationHandler defaultTracingObservationHandler(Tracer tracer) {
        return new DefaultTracingObservationHandler(tracer) {
            @Override
            public void onError(Observation.Context context) {
                @Nullable Throwable error = context.getError();
                if (error != null) {
                    getRequiredSpan(context).error(new RedactedSpanException(error));
                }
            }
        };
    }

    /**
     * Replaces Spring Boot's default {@link PropagatingReceiverTracingObservationHandler} so server
     * receiver spans record only {@link RedactedSpanException} details on failure.
     *
     * @param tracer auto-configured Micrometer {@link Tracer}
     * @param propagator auto-configured trace context {@link Propagator}
     * @return error-redacting {@link PropagatingReceiverTracingObservationHandler}
     */
    @Bean
    @Order(MicrometerTracingAutoConfiguration.RECEIVER_TRACING_OBSERVATION_HANDLER_ORDER)
    public PropagatingReceiverTracingObservationHandler<ReceiverContext<?>>
            propagatingReceiverTracingObservationHandler(Tracer tracer, Propagator propagator) {
        return new PropagatingReceiverTracingObservationHandler<>(tracer, propagator) {
            @Override
            public void onError(ReceiverContext<?> context) {
                @Nullable Throwable error = context.getError();
                if (error != null) {
                    getRequiredSpan(context).error(new RedactedSpanException(error));
                }
            }
        };
    }

    /**
     * Replaces Spring Boot's default {@link PropagatingSenderTracingObservationHandler} so outbound
     * sender spans record only {@link RedactedSpanException} details on failure.
     *
     * @param tracer auto-configured Micrometer {@link Tracer}
     * @param propagator auto-configured trace context {@link Propagator}
     * @return error-redacting {@link PropagatingSenderTracingObservationHandler}
     */
    @Bean
    @Order(MicrometerTracingAutoConfiguration.SENDER_TRACING_OBSERVATION_HANDLER_ORDER)
    public PropagatingSenderTracingObservationHandler<SenderContext<?>> propagatingSenderTracingObservationHandler(
            Tracer tracer, Propagator propagator) {
        return new PropagatingSenderTracingObservationHandler<>(tracer, propagator) {
            @Override
            public void onError(SenderContext<?> context) {
                @Nullable Throwable error = context.getError();
                if (error != null) {
                    getRequiredSpan(context).error(new RedactedSpanException(error));
                }
            }
        };
    }
}
