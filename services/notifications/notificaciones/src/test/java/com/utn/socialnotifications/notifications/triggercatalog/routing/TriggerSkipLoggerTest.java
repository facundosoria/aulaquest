package com.utn.socialnotifications.notifications.triggercatalog.routing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class TriggerSkipLoggerTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final TriggerSkipLogger skipLogger = new TriggerSkipLogger(objectMapper);

    private Logger underlying;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() {
        underlying = (Logger) LoggerFactory.getLogger(TriggerSkipLogger.class);
        appender = new ListAppender<>();
        appender.start();
        underlying.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        underlying.detachAppender(appender);
    }

    @Test
    void emitsStructuredWarnLogForUnknownTriggerWithoutPayload() throws Exception {
        UUID eventId = UUID.randomUUID();

        skipLogger.logSkipped(eventId, "EVENTO_EXPERIMENTAL", "tema-cursos", TriggerSkipReason.TRIGGER_NOT_FOUND);

        assertEquals(1, appender.list.size());
        ILoggingEvent event = appender.list.get(0);
        assertEquals(Level.WARN, event.getLevel());
        JsonNode json = objectMapper.readTree(event.getFormattedMessage());
        assertEquals("notification_event_skipped", json.get("event").asText());
        assertEquals("TRIGGER_NOT_FOUND", json.get("reason").asText());
        assertEquals(eventId.toString(), json.get("event_id").asText());
        assertEquals("EVENTO_EXPERIMENTAL", json.get("event_type").asText());
        assertEquals("tema-cursos", json.get("producer").asText());
        assertTrue(json.has("timestamp"));
        assertFalse(json.has("payload"), "the skip log must not expose the event payload");
    }

    @Test
    void emitsInactiveTriggerReason() throws Exception {
        skipLogger.logSkipped(UUID.randomUUID(), "RANKING_P10_ALERTA", "tema-ranking",
                TriggerSkipReason.TRIGGER_INACTIVE);

        JsonNode json = objectMapper.readTree(appender.list.get(0).getFormattedMessage());
        assertEquals("TRIGGER_INACTIVE", json.get("reason").asText());
        assertEquals("RANKING_P10_ALERTA", json.get("event_type").asText());
    }
}
