package ar.edu.utn.frc.tup.p4.platform.stubs;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/** Verifies that the real topic feeds the same list the demo's "Eventos recibidos" view reads. */
class BusEventsDevListenerTest {
    private static final String EVENT = "{\"event_id\":\"7a3e813f-b88c-4cf2-9e8a-0d8591ef528c\","
            + "\"event_type\":\"CHALLENGE_COMPLETED\",\"event_version\":1,\"producer\":\"tema-03-challenges-service\","
            + "\"payload\":{\"id_attempt\":\"e1582fc8-12c8-4770-bc56-02f4a13d7821\"}}";

    private EventosBusStubController store;
    private BusEventsDevListener listener;

    @BeforeEach
    void setUp() {
        store = new EventosBusStubController();
        listener = new BusEventsDevListener(new ObjectMapper(), store);
    }

    @Test
    void anEventReadFromTheTopicAppearsInTheDemoList() {
        listener.onMessage(EVENT);

        assertThat(store.listarEventos()).singleElement().satisfies(event -> {
            assertThat(event).containsEntry("event_type", "CHALLENGE_COMPLETED")
                    .containsEntry("producer", "tema-03-challenges-service");
            assertThat(event.get("payload")).isInstanceOf(Map.class);
        });
    }

    @Test
    void eventsKeepTheirArrivalOrderWhetherTheyComeFromTheTopicOrOverHttp() {
        store.recibirEvento(Map.of("event_type", "FROM_HTTP"));
        listener.onMessage(EVENT);

        assertThat(store.listarEventos()).extracting(event -> event.get("event_type"))
                .containsExactly("FROM_HTTP", "CHALLENGE_COMPLETED");
    }

    @Test
    void aMessageThatIsNotJsonIsSkippedWithoutBreakingTheConsumer() {
        listener.onMessage("not json");
        listener.onMessage("");

        assertThat(store.listarEventos()).isEmpty();
    }
}
