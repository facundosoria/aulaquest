package com.utn.socialnotifications.chat.message;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Records rejection metrics for message content filtering.
 */
@Component
public final class RejectionMetrics {

    /**
     * Logger for rejection events.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(RejectionMetrics.class);

    /**
     * Meter registry for counters.
     */
    private final MeterRegistry meterRegistry;

    /**
     * Constructs rejection metrics with the provided meter registry.
     *
     * @param aMeterRegistry the meter registry for counters
     */
    public RejectionMetrics(final MeterRegistry aMeterRegistry) {
        this.meterRegistry = aMeterRegistry;
    }

    /**
     * Records a rejection event.
     *
     * @param type the type of rejection
     * @param roomId the room identifier
     * @param senderId the sender identifier
     */
    public void record(final ContentRejection type, final UUID roomId, final UUID senderId) {
        if (type == null) {
            return;
        }

        final Counter counter = Counter.builder("chat.message.rejected")
                .tag("type", type.name())
                .register(meterRegistry);
        counter.increment();

        LOGGER.warn("Message rejected: type={}, roomId={}, senderId={}", type.name(), roomId, senderId);
    }
}
