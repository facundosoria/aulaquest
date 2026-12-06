package ar.edu.utn.frc.tup.p4.platform.stubs;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Feeds the demo's events view with what the engine really publishes.
 * It reads challenges.events with its own consumer group and stores each
 * event in the list the HTTP stub fills. Active only with the dev stubs.
 */
@Component
@Profile("dev & !prod")
@ConditionalOnProperty(name = "challenge.stubs.enabled", havingValue = "true")
public class BusEventsDevListener {

    /** Logger for skipped messages. */
    private static final Logger LOGGER = LoggerFactory.getLogger(BusEventsDevListener.class);
    /** Shape of the event envelope stored by the demo view. */
    private static final TypeReference<Map<String, Object>> EVENT_TYPE = new TypeReference<>() { };

    /** Mapper for the event envelope. */
    private final ObjectMapper objectMapper;
    /** Store behind the demo view. */
    private final EventosBusStubController store;

    /** Creates the listener.
     * @param mapper JSON mapper
     * @param eventsStore stub that stores the events shown by the demo
     */
    public BusEventsDevListener(ObjectMapper mapper, EventosBusStubController eventsStore) {
        objectMapper = mapper;
        store = eventsStore;
    }

    /** Stores one event; a message that is not JSON is logged and skipped.
     * @param message event envelope as published
     */
    @KafkaListener(id = "dev-demo-events", topics = "${app.kafka.topic.results:challenges.events}",
            groupId = "${app.kafka.consumer.demo-group-id:engine-challenge-demo-events}")
    public void onMessage(String message) {
        try {
            store.registrar(objectMapper.readValue(message, EVENT_TYPE));
        } catch (JacksonException malformed) {
            LOGGER.warn("DEMO_EVENT_SKIPPED reason=malformed-json", malformed);
        }
    }
}
