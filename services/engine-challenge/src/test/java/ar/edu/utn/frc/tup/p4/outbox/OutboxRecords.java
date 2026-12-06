package ar.edu.utn.frc.tup.p4.outbox;

import java.util.Objects;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.mockito.ArgumentMatchers;

/** Mockito matchers for the records the outbox publisher hands to Kafka. */
public final class OutboxRecords {

    private OutboxRecords() {
    }

    /**
     * Matches the record of one stored event.
     * @param topic destination topic
     * @param key message key
     * @param payload exact stored bytes
     * @return matcher of that record
     */
    public static ProducerRecord<String, String> sent(String topic, String key, String payload) {
        return ArgumentMatchers.argThat(record -> record != null && Objects.equals(topic, record.topic())
                && Objects.equals(key, record.key()) && Objects.equals(payload, record.value()));
    }

    /**
     * Matches any record sent to a topic.
     * @param topic destination topic
     * @return matcher of records to that topic
     */
    public static ProducerRecord<String, String> to(String topic) {
        return ArgumentMatchers.argThat(record -> record != null && Objects.equals(topic, record.topic()));
    }

    /**
     * Matches any record.
     * @return matcher of any record
     */
    public static ProducerRecord<String, String> anyRecord() {
        return ArgumentMatchers.argThat(Objects::nonNull);
    }
}
