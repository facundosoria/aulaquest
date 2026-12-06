package ar.edu.utn.frc.tup.p4.services.outbox;

import ar.edu.utn.frc.tup.p4.entities.IntegrationOutboxEvent;
import ar.edu.utn.frc.tup.p4.repositories.IntegrationOutboxEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.verify;

/** Verifies that the outbox stores the exact broker record instead of rebuilding it later. */
@ExtendWith(MockitoExtension.class)
class OutboxEventEnqueuerTest {

    @Mock
    private IntegrationOutboxEventRepository repository;

    @Test
    void persistsEnvelopeIdentityAndBinaryHeaders() {
        ObjectMapper mapper = new ObjectMapper();
        UUID eventId = UUID.randomUUID();
        OutboxEventEnqueuer enqueuer = new OutboxEventEnqueuer(repository, mapper);

        enqueuer.enqueue(new OutboxEnvelope(eventId, "courses.events", "cohort-1",
                "{\"event_id\":\"" + eventId + "\"}",
                Map.of("traceparent", "00-abc".getBytes(StandardCharsets.UTF_8),
                        "opaque", new byte[]{0, 1, 2})));

        ArgumentCaptor<IntegrationOutboxEvent> saved = ArgumentCaptor.forClass(IntegrationOutboxEvent.class);
        verify(repository).save(saved.capture());
        IntegrationOutboxEvent event = saved.getValue();
        assertEquals(eventId, event.getEventId());
        assertEquals("courses.events", event.getTopic());
        assertEquals("cohort-1", event.getMessageKey());
        assertNotNull(event.getCreatedAt());
        assertEquals(event.getCreatedAt(), event.getAvailableAt());
        Map<String, byte[]> headers = OutboxEventEnqueuer.decodeHeaders(mapper, event.getHeadersJson());
        assertArrayEquals("00-abc".getBytes(StandardCharsets.UTF_8), headers.get("traceparent"));
        assertArrayEquals(new byte[]{0, 1, 2}, headers.get("opaque"));
    }
}
