package edu.jefferson.spine.support;

import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SpanProcessor;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * In-memory OpenTelemetry {@link SpanProcessor} recording completed {@link SpanData} instances for
 * integration test assertions on span parentage, attribute hygiene, and exception redaction.
 */
public final class RecordingSpanProcessor implements SpanProcessor {

    private final CopyOnWriteArrayList<SpanData> completedSpans = new CopyOnWriteArrayList<>();

    @Override
    public void onStart(Context parentContext, ReadWriteSpan span) {}

    @Override
    public boolean isStartRequired() {
        return false;
    }

    @Override
    public void onEnd(ReadableSpan span) {
        completedSpans.add(span.toSpanData());
    }

    @Override
    public boolean isEndRequired() {
        return true;
    }

    public List<SpanData> spans() {
        return List.copyOf(completedSpans);
    }

    public void clear() {
        completedSpans.clear();
    }
}
