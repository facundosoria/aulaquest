package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.configs.ObservabilityProperties;
import ar.edu.utn.frc.tup.p4.configs.ObservabilityQueryRunner;
import ar.edu.utn.frc.tup.p4.configs.OutboxFailureMetrics;
import ar.edu.utn.frc.tup.p4.configs.OutboxMetrics;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.impl.OutboxRelayServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.transaction.PlatformTransactionManager;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Integration test for the outbox pending metric and relay using a real database (US-5219 T07).
 */
@DataJpaTest
class OutboxPendingMetricIntegrationTest {

    private static final Instant T0 = Instant.parse("2026-10-01T12:00:00Z");

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private OrderRepository orderRepository;

    @MockitoBean
    private KafkaTemplate<String, String> kafkaTemplate;

    private OutboxRelayServiceImpl relayService;
    private SimpleMeterRegistry meterRegistry;
    private Gauge gauge;
    private Clock clock;

    @BeforeEach
    void setUp() {
        clock = Clock.fixed(T0, ZoneOffset.UTC);
        MessagingProperties properties = new MessagingProperties();
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

        meterRegistry = new SimpleMeterRegistry();
        ObservabilityProperties observability = new ObservabilityProperties();
        OutboxFailureMetrics failureMetrics = new OutboxFailureMetrics(outboxEventRepository, meterRegistry,
                observability, clock, new ObservabilityQueryRunner(transactionManager, observability));
        relayService = new OutboxRelayServiceImpl(
                outboxEventRepository,
                orderRepository,
                kafkaTemplate,
                transactionTemplate,
                properties,
                clock,
                failureMetrics
        );

        OutboxMetrics metrics = new OutboxMetrics(outboxEventRepository, meterRegistry);
        metrics.registerMetrics();
        gauge = meterRegistry.find("market.outbox.pending").gauge();
    }

    private OutboxEventEntity row(UUID id, String eventType) {
        return OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .aggregateType(OutboxEventEntity.AGGREGATE_OFFER)
                .aggregateId(7L)
                .messageKey("COURSE_123")
                .topic("market.events")
                .eventType(eventType)
                .payload("{\"eventId\":\"" + id + "\"}")
                .createdAt(T0)
                .build();
    }

    @Test
    @DisplayName("US-5219 T07 CA7: metric decreases when rows are successfully relayed with real JPA")
    void relayPendingEvents_shouldDecreaseMetric_whenSendSucceeds() {
        // Arrange: 2 pending rows
        OutboxEventEntity first = row(new UUID(0L, 1L), "EVT_1");
        OutboxEventEntity second = row(new UUID(0L, 2L), "EVT_2");
        entityManager.persist(first);
        entityManager.persist(second);
        entityManager.flush();
        entityManager.clear();

        assertThat(gauge.value()).isEqualTo(2.0);

        // Mock Kafka to succeed
        when(kafkaTemplate.send(org.mockito.ArgumentMatchers.<ProducerRecord<String, String>>any()))
                .thenReturn(CompletableFuture.completedFuture(null));

        // Act
        relayService.relayPendingEvents();

        // Assert: metric is now 0
        assertThat(gauge.value()).isEqualTo(0.0);
    }

    @Test
    @DisplayName("US-5219 T07 CA7: metric does not decrease when a send fails and the row waits for its retry")
    void relayPendingEvents_shouldKeepMetric_whenSendFails() {
        // Arrange: 1 pending row
        OutboxEventEntity failing = row(new UUID(0L, 3L), "EVT_FAIL");
        entityManager.persist(failing);
        entityManager.flush();
        entityManager.clear();

        assertThat(gauge.value()).isEqualTo(1.0);

        // Mock Kafka to fail
        CompletableFuture<org.springframework.kafka.support.SendResult<String, String>> failedFuture = new CompletableFuture<>();
        failedFuture.completeExceptionally(new RuntimeException("Broker down"));
        when(kafkaTemplate.send(org.mockito.ArgumentMatchers.<ProducerRecord<String, String>>any())).thenReturn(failedFuture);

        // Act: 1st attempt fails, row stays pending (waiting)
        relayService.relayPendingEvents();

        // Assert: still counts as pending
        assertThat(gauge.value()).isEqualTo(1.0);

        // Act: verify attempts updated in DB
        OutboxEventEntity reloaded = outboxEventRepository.findById(new UUID(0L, 3L)).orElseThrow();
        assertThat(reloaded.getAttempts()).isEqualTo(1);
        assertThat(reloaded.isProcessed()).isFalse();
        assertThat(reloaded.isFailed()).isFalse();
    }
}
