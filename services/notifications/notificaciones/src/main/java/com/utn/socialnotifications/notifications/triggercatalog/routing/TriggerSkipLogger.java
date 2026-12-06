package com.utn.socialnotifications.notifications.triggercatalog.routing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Emits a structured JSON log of level WARN whenever a notification event is discarded because
 * its trigger is unknown or inactive (G02-T13, SKIP-08/09). Skipping is a normal outcome and must
 * never surface as an application error; this logger only records the reason for observability.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class TriggerSkipLogger {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(TriggerSkipLogger.class);

    /** Fixed event name carried by every skip log line. */
    private static final String EVENT_NAME = "notification_event_skipped";

    /** Jackson object mapper. */
    private final ObjectMapper objectMapper;

    /**
     * Creates the skip logger.
     *
     * @param mapper Jackson object mapper.
     */
    public TriggerSkipLogger(final ObjectMapper mapper) {
        this.objectMapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    /**
     * Logs one skipped event.
     *
     * @param eventId event identifier.
     * @param eventType event type identifier.
     * @param producer service that published the event.
     * @param reason stable skip reason.
     */
    public void logSkipped(final UUID eventId, final String eventType, final String producer,
                           final TriggerSkipReason reason) {
        TriggerSkipLog entry = new TriggerSkipLog(EVENT_NAME, reason, eventId, eventType, producer, Instant.now());
        try {
            LOGGER.warn("{}", objectMapper.writeValueAsString(entry));
        } catch (JsonProcessingException exception) {
            LOGGER.warn("notification_event_skipped eventId={} eventType={} reason={}",
                    eventId, eventType, reason, exception);
        }
    }
}
