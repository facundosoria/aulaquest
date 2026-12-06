package ar.edu.utn.frc.tup.p4.community.integration.kafka.fixtures;

import ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer.AbstractConsumer;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class AlwaysFailingConsumer extends AbstractConsumer {
    private int failures;

    public AlwaysFailingConsumer(final ObjectMapper pObjectMapper,
                                 final ProcessedEventRepository pProcessedEventRepository) {
        super(pObjectMapper, pProcessedEventRepository, "tema-14-community-service", 1);
    }

    @KafkaListener(topics = "community.failing.events", groupId = "failing-test-group")
    public void listen(final ConsumerRecord<String, String> record) {
        handle(record.value(), record.topic(), () -> { });
    }

    @Override
    protected void processEvent(final Envelope envelope, final JsonNode payload, final String topic) {
        failures++;
        throw new IllegalStateException("intended failure " + failures);
    }

    public int getFailures() {
        return failures;
    }
}
