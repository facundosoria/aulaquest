package ar.edu.utn.frc.tup.p4.community.integration.kafka.fixtures;

import ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer.AbstractConsumer;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class CoursesRecordingConsumer extends AbstractConsumer {
    private final List<JsonNode> payloads = new ArrayList<>();
    private final String coursesTopic = "courses.events";

    public CoursesRecordingConsumer(final ObjectMapper pObjectMapper,
                                    final ProcessedEventRepository pProcessedEventRepository) {
        super(pObjectMapper, pProcessedEventRepository, "tema-14-community-service", 1);
    }

    @KafkaListener(topics = "courses.events", groupId = "courses-test-group")
    public void listen(final ConsumerRecord<String, String> record) {
        handle(record.value(), record.topic(), () -> { });
    }

    @Override
    protected void processEvent(final Envelope envelope, final JsonNode payload, final String topic) {
        final UUID eventId = UUID.fromString(envelope.eventId());

        if (!markProcessed(eventId, topic != null ? topic : coursesTopic, envelope.organizationId())) {
            return;
        }

        payloads.add(payload);
    }

    public List<JsonNode> getPayloads() {
        return payloads;
    }

    public void clear() {
        payloads.clear();
    }
}
