package ar.edu.utn.frc.tup.p4.llm.kafka;

import ar.edu.utn.frc.tup.p4.llm.grading.GradingInferenceStatusEventParser;
import ar.edu.utn.frc.tup.p4.services.GradingInferenceWakeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Consumes the inference status events of the mixed LLM topic so a finished
 * grading inference is looked up at once, not on the poll cadence.
 * It uses its own group: sharing another one would split partitions.
 * A broken event is rethrown so the container retries and dead-letters it.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.engine.grading.inference", name = "events-enabled", havingValue = "true")
public class GradingInferenceStatusListener {
    /** Event validation. */
    private final GradingInferenceStatusEventParser parser;
    /** Brings the scheduled lookup forward. */
    private final GradingInferenceWakeService wake;

    /**
     * Applies one inference status event and acknowledges it only after handling it.
     * @param record event envelope
     * @param acknowledgment manual Kafka acknowledgement
     */
    @KafkaListener(topics = "${app.llm.kafka.topic}", groupId = "${app.llm.kafka.group-id}-grading",
            containerFactory = LlmKafkaConfiguration.LISTENER_FACTORY_BEAN)
    public void onEvent(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        parser.parse(record.key(), record.value()).ifPresent(event -> {
            int woken = wake.wake(event.inferenceId(), event.externalReference());
            log.debug("Grading inference event {} status {} woke {} lookups", event.eventId(), event.status(),
                    woken);
        });
        acknowledgment.acknowledge();
    }
}
