package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.impl.OutboxWriter;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.OutboxRouting;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * GitHub #358 / Task #14241: under the {@code kafka} transport a committed outbox row is sent without waiting for the
 * scheduled tick, which is pushed an hour away; a rolled-back row is never sent. Kafka is a mocked
 * {@link KafkaTemplate}: there is no broker here.
 */
@SpringBootTest(properties = {
    "market.messaging.transport=kafka",
    "spring.kafka.listener.auto-startup=false",
    "market.messaging.relay.interval-ms=3600000",
    "market.messaging.relay.wake-on-commit=true"
})
@DisplayName("GitHub #358 / Task #14241: a committed outbox row wakes the relay")
class OutboxRelayOnCommitIntegrationTest {

    private static final String TOPIC = "market.events";
    private static final Duration WAIT = Duration.ofSeconds(5);

    @MockitoBean
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private OutboxWriter outboxWriter;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @BeforeEach
    void kafkaAcceptsEverySend() {
        when(kafkaTemplate.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));
    }

    @Test
    @DisplayName("the commit sends and marks the row without any scheduled tick")
    void committedRow_should_beSentWithoutTheTick() {
        UUID rowId = transactionTemplate.execute(status -> append());

        await().atMost(WAIT).untilAsserted(() -> {
            OutboxEventEntity row = outboxEventRepository.findById(rowId).orElseThrow();
            assertThat(row.isProcessed()).isTrue();
            assertThat(row.getProcessedAt()).isNotNull();
        });
        verify(kafkaTemplate, atLeastOnce()).send(argThat(carries(rowId)));
    }

    @Test
    @DisplayName("a rolled-back row is never written nor sent")
    void rolledBackRow_should_neverBeSent() {
        UUID rowId = transactionTemplate.execute(status -> {
            UUID id = append();
            status.setRollbackOnly();
            return id;
        });

        await().during(Duration.ofSeconds(1)).atMost(WAIT).untilAsserted(() ->
                verify(kafkaTemplate, never()).send(argThat(carries(rowId))));
        assertThat(outboxEventRepository.findById(rowId)).isEmpty();
    }

    private UUID append() {
        return outboxWriter.append(TOPIC, new OutboxRouting(OutboxEventEntity.AGGREGATE_OFFER, 1L, "COURSE_T14241",
                TestOrganizations.ORG_A), EventEnvelope.of("T14241_PROBE", "market-service", Map.of("probe", "1")));
    }

    private static org.mockito.ArgumentMatcher<ProducerRecord<String, String>> carries(UUID rowId) {
        return record -> record != null && record.value() != null && record.value().contains(rowId.toString());
    }
}
