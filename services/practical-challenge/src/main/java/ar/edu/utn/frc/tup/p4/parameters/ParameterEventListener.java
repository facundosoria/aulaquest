package ar.edu.utn.frc.tup.p4.parameters;

import lombok.RequiredArgsConstructor;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Consumes the administration topic and hands each message to {@link ParameterEventHandler}. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.parameters.kafka", name = "enabled", havingValue = "true")
@SuppressWarnings("PMD.CommentSize")
public class ParameterEventListener {

    /** Applies the events this service cares about. */
    private final ParameterEventHandler handler;

    /**
     * Processes one record. A record without a value is ignored; unknown event types and keys are ignored by
     * the handler, and a message that is not JSON is parked in the dead letter topic.
     * @param record the plain JSON envelope published by the Backoffice
     */
    @KafkaListener(topics = "${app.parameters.kafka.topic}", groupId = "${app.parameters.kafka.group-id}",
            containerFactory = ParameterKafkaConfiguration.LISTENER_FACTORY_BEAN)
    public void onEvent(ConsumerRecord<String, String> record) {
        if (record.value() != null) {
            handler.handle(record.value());
        }
    }
}
