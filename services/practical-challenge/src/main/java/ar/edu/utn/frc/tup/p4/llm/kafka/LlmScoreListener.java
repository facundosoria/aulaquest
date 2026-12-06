package ar.edu.utn.frc.tup.p4.llm.kafka;

import ar.edu.utn.frc.tup.p4.llm.LlmKafkaHeaders;
import ar.edu.utn.frc.tup.p4.llm.score.InvalidLlmEventException;
import ar.edu.utn.frc.tup.p4.llm.score.LlmScoreProcessor;
import ar.edu.utn.frc.tup.p4.llm.score.LlmScoreRecord;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/** Consumes the mixed LLM topic and keeps only SCORE_* events. */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.llm.kafka", name = "enabled", havingValue = "true")
public class LlmScoreListener {

    /** Score event application service. */
    private final LlmScoreProcessor processor;

    /**
     * Processes one plain JSON record and acknowledges only after handling it.
     * @param record event envelope and Kafka contract metadata
     * @param acknowledgment manual Kafka acknowledgement
     */
    @KafkaListener(topics = "${app.llm.kafka.topic}", groupId = "${app.llm.kafka.group-id}",
            containerFactory = LlmKafkaConfiguration.LISTENER_FACTORY_BEAN)
    public void onEvent(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        try {
            processor.process(new LlmScoreRecord(record.key(),
                    header(record, LlmKafkaHeaders.EVENT_ID), header(record, LlmKafkaHeaders.EVENT_TYPE),
                    header(record, LlmKafkaHeaders.TRACEPARENT), header(record, LlmKafkaHeaders.REQUEST_ID),
                    header(record, LlmKafkaHeaders.ORGANIZATION_ID), record.value()));
            acknowledgment.acknowledge();
        } catch (InvalidLlmEventException invalid) {
            log.warn("Ignoring invalid LLM score event: {}", invalid.getMessage());
            acknowledgment.acknowledge();
        }
    }

    private String header(ConsumerRecord<String, String> record, String name) {
        var found = record.headers().lastHeader(name);
        return found == null ? null : new String(found.value(), StandardCharsets.UTF_8);
    }
}
