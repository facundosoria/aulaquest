package com.utn.tpi.roadmap.parameters;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.events.EventEnvelope;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Declares the catalog at startup without a student aggregate, and retries until
 * Kafka confirms it. The outbox cannot carry this event: it is global, and the
 * outbox requires an organization and a student key.
 */
@RequiredArgsConstructor
public class ParameterCatalogPublisher {

    /** Own scheduler: a blocked send must not delay the outbox poller. */
    public static final String SCHEDULER = "parameterCatalogScheduler";

    /** Pause between attempts, from the end of the previous one. */
    private static final String RETRY_DELAY = "${app.parameters.catalog.retry-delay-ms:30000}";

    /** Where the declaration stands. */
    private enum Declaration {
        /** Nothing confirmed and no send in flight. */
        PENDING,
        /** A send is in flight. */
        SENDING,
        /** Kafka confirmed it. */
        DECLARED,
        /** It can never succeed with this configuration. */
        ABANDONED
    }

    /** Canonical declaration. */
    private final ParameterCatalog catalog;
    /** Existing snake_case envelope serializer. */
    private final ObjectMapper mapper;
    /** Existing string producer; no organization headers are added here. */
    private final KafkaTemplate<Object, Object> kafka;
    /** Existing domain topic setting. */
    private final String topic;
    /** Existing producer identity setting. */
    private final String producer;
    /** Recoverable publication diagnostics. */
    private final ParameterDiagnostics diagnostics;
    /** Shared by every attempt: a send can reach Kafka and still report a failure. */
    private final UUID eventId = UUID.randomUUID();
    /** Updated from the producer thread when a send completes. */
    private final AtomicReference<Declaration> state = new AtomicReference<>(Declaration.PENDING);

    /** Primer intento, tolerando fallas síncronas y asíncronas del envío. */
    public void publishNow() {
        declare();
    }

    /** Tries again while nothing is confirmed; it is a no-op afterwards. */
    @Scheduled(initialDelayString = RETRY_DELAY, fixedDelayString = RETRY_DELAY, scheduler = SCHEDULER)
    public void retryUntilDeclared() {
        declare();
    }

    private void declare() {
        if (!state.compareAndSet(Declaration.PENDING, Declaration.SENDING)) {
            return;
        }
        if (topic == null || topic.isBlank()) {
            diagnostics.warn("topic-empty");
            state.set(Declaration.ABANDONED);
            return;
        }
        var payload = new ParameterCatalog.Snapshot(ParameterCatalog.OWNER,
                ParameterCatalog.CATALOG_VERSION, catalog.parameters());
        var event = new EventEnvelope<>(eventId, "PARAMETER_CATALOG_DECLARED",
                EventEnvelope.EVENT_VERSION, Instant.now(), producer, payload);
        try {
            send(mapper.writeValueAsString(event));
        } catch (JsonProcessingException exception) {
            diagnostics.warn("publish-failed");
            state.set(Declaration.ABANDONED);
        }
    }

    private void send(String body) {
        try {
            kafka.send(topic, ParameterCatalog.OWNER, body).whenComplete((result, failure) -> {
                if (failure == null) {
                    state.set(Declaration.DECLARED);
                } else {
                    diagnostics.warn("publish-failed");
                    state.set(Declaration.PENDING);
                }
            });
        } catch (RuntimeException exception) {
            diagnostics.warn("publish-failed");
            state.set(Declaration.PENDING);
        }
    }
}
