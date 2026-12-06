package ar.edu.utn.frc.tup.p4.llm.kafka;

import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringOperationDispatcher;
import ar.edu.utn.frc.tup.p4.llm.LlmKafkaHeaders;
import ar.edu.utn.frc.tup.p4.llm.authoring.AuthoringStatusEventParser;
import ar.edu.utn.frc.tup.p4.llm.authoring.AuthoringStatusRecord;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Consumes the authoring status events of the mixed LLM topic instead of polling.
 * It uses its own group: sharing the score one would split partitions.
 * A broken event is rethrown so the container retries and dead-letters it.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.authoring.llm", name = "events-enabled", havingValue = "true")
public class AuthoringStatusListener {

    /** Event validation. */
    private final AuthoringStatusEventParser parser;

    /** Operation reconciliation. */
    private final AuthoringOperationDispatcher dispatcher;

    /**
     * Applies one authoring status event and acknowledges it only after handling it.
     * @param record event envelope and Kafka contract metadata
     * @param acknowledgment manual Kafka acknowledgement
     */
    @KafkaListener(topics = "${app.llm.kafka.topic}", groupId = "${app.llm.kafka.group-id}-authoring",
            containerFactory = LlmKafkaConfiguration.LISTENER_FACTORY_BEAN)
    public void onEvent(ConsumerRecord<String, String> record, Acknowledgment acknowledgment) {
        parser.parse(new AuthoringStatusRecord(record.key(),
                header(record, LlmKafkaHeaders.EVENT_ID), header(record, LlmKafkaHeaders.EVENT_TYPE),
                header(record, LlmKafkaHeaders.TRACEPARENT), header(record, LlmKafkaHeaders.REQUEST_ID),
                header(record, LlmKafkaHeaders.ORGANIZATION_ID), record.value()))
                .ifPresent(event -> {
                    boolean settled = dispatcher.onRemoteStatus(event.requestId().toString(),
                            event.courseCohortId().toString(), event.challengeId().toString(),
                            event.status(), event.failureCode());
                    log.debug("Authoring event {} for request {} settled={}", event.eventId(),
                            event.requestId(), settled);
                });
        acknowledgment.acknowledge();
    }

    private String header(ConsumerRecord<String, String> record, String name) {
        var found = record.headers().lastHeader(name);
        return found == null ? null : new String(found.value(), StandardCharsets.UTF_8);
    }
}
