package ar.edu.utn.frc.tup.p4.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.ClockConfig;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Verifies persisted historical payload replay across Kafka ACK and database rollback. */
@EmbeddedKafka(partitions = 1, topics = OutboxPublisherPostgresKafkaIntegrationTest.TOPIC,
        bootstrapServersProperty = "spring.kafka.bootstrap-servers")
@SpringBootTest(classes = OutboxPublisherPostgresKafkaIntegrationTest.TestApplication.class, properties = {
    "app.outbox.publisher-enabled=true",
    "app.kafka.topic.results=" + OutboxPublisherPostgresKafkaIntegrationTest.TOPIC,
    "spring.kafka.consumer.auto-offset-reset=earliest",
    "spring.jpa.show-sql=false",
    "spring.main.web-application-type=none",
    "spring.flyway.enabled=true",
    "spring.jpa.hibernate.ddl-auto=validate",
    "eureka.client.enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OutboxPublisherPostgresKafkaIntegrationTest {
    static final String TOPIC = "p7-outbox-publication";
    private static final String STUDENT_KEY = "20000000-0000-0000-0000-000000000003";
    private static final UUID EVENT_ID = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID ATTEMPT_ID = UUID.fromString("20000000-0000-0000-0000-000000000002");

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(OutboxPublisherPostgresKafkaIntegrationTest.class);

    @Autowired
    private OutboxEventRepository events;
    @Autowired
    private OutboxPublisher publisher;
    @Autowired
    private Clock clock;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private KafkaListenerEndpointRegistry listenerRegistry;
    @Autowired
    private CapturedMessages capturedMessages;
    @MockitoSpyBean(name = "kafkaTemplate")
    private KafkaTemplate<String, String> kafka;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
    }

    @BeforeEach
    void cleanStateAndWaitForKafkaAssignment() throws Exception {
        events.deleteAll();
        capturedMessages.clear();
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("p7-outbox-observer"), 1);
    }

    @Test
    void newPublisherReplaysTheSameEventAfterAcknowledgmentAndDatabaseRollback() throws Exception {
        verifyAcknowledgmentRollbackReplay(publisher::publishPendingEvents);
    }

    @Test
    void newPublisherContinuesAStaleHistoricalClaim() throws Exception {
        verifyHistoricalEventRecovery(OutboxEventStatus.PUBLISHING, 0,
                LocalDateTime.now().minusMinutes(2), STUDENT_KEY, publisher::publishPendingEvents);
    }

    @Test
    void historicalNullMessageKeyPublishesTheExactPayloadUnderItsAggregateIdentity() throws Exception {
        verifyHistoricalEventRecovery(OutboxEventStatus.PENDING, 0, null, null, publisher::publishPendingEvents);
    }

    @Test
    void firstAcknowledgmentFailureCommitsPendingStateWithoutChangingThePayload() throws Exception {
        String payload = historicalPayload();
        events.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(EVENT_ID).aggregateType("Attempt")
                .aggregateId(ATTEMPT_ID).messageKey(STUDENT_KEY).eventType("CHALLENGE_COMPLETED")
                .payload(payload).status(OutboxEventStatus.PENDING).createdBy(UUID.fromString(STUDENT_KEY))
                .createdAt(LocalDateTime.now()).attemptCount(0).build());
        doReturn(CompletableFuture.failedFuture(new TimeoutException("ack timed out")))
                .when(kafka).send(OutboxRecords.sent(TOPIC, STUDENT_KEY, payload));

        publisher.publishPendingEvents();

        assertThat(events.findById(EVENT_ID)).hasValueSatisfying(event -> {
            assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
            assertThat(event.getAttemptCount()).isEqualTo(1);
            assertThat(event.getLastError()).contains("ack timed out");
            assertThat(event.getUpdatedAt()).isNotNull();
            assertThat(event.getPublishedAt()).isNull();
            assertThat(event.getPayload()).isEqualTo(payload);
        });
    }

    @Test
    void twoPublishersRunningInParallelPublishEachEventExactlyOnce() throws Exception {
        int total = 120;
        Set<String> expected = new HashSet<>();
        for (int i = 0; i < total; i++) {
            UUID id = UUID.randomUUID();
            expected.add(id.toString());
            events.saveAndFlush(pendingEvent(id, "{\"eventId\":\"" + id + "\"}"));
        }
        doAnswer(invocation -> {
            Thread.sleep(10);
            return invocation.callRealMethod();
        }).when(kafka).send(OutboxRecords.to(TOPIC));
        OutboxPublisher second = new OutboxPublisher(events, kafka, clock, transactionManager, TOPIC);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<?>> runs = new ArrayList<>();
            for (OutboxPublisher instance : List.of(publisher, second)) {
                runs.add(pool.submit(() -> {
                    start.await();
                    for (int poll = 0; poll < 3; poll++) {
                        instance.publishPendingEvents();
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> run : runs) {
                run.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        Set<String> delivered = new HashSet<>();
        for (int i = 0; i < total; i++) {
            delivered.add(capturedMessages.take().key());
        }
        assertThat(delivered).isEqualTo(expected);
        assertThat(capturedMessages.pollOrNull(1000)).as("no event is delivered twice").isNull();
        assertThat(events.findAll()).hasSize(total).allSatisfy(event -> {
            assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PUBLISHED);
            assertThat(event.getPublishedAt()).isNotNull();
        });
    }

    @Test
    void rowLocksAreReleasedWhileTheBrokerAcknowledgmentIsPending() throws Exception {
        events.saveAndFlush(pendingEvent(EVENT_ID, historicalPayload()));
        CountDownLatch sending = new CountDownLatch(1);
        CountDownLatch releaseBroker = new CountDownLatch(1);
        doAnswer(invocation -> {
            sending.countDown();
            assertThat(releaseBroker.await(10, TimeUnit.SECONDS)).isTrue();
            return invocation.callRealMethod();
        }).when(kafka).send(OutboxRecords.to(TOPIC));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> publishing = pool.submit(publisher::publishPendingEvents);
            assertThat(sending.await(10, TimeUnit.SECONDS)).isTrue();

            TransactionTemplate probeTransaction = new TransactionTemplate(transactionManager);
            Future<Optional<OutboxEventEntity>> probe = pool.submit(
                    () -> probeTransaction.execute(status -> events.findByIdForUpdate(EVENT_ID)));

            assertThat(probe.get(5, TimeUnit.SECONDS)).hasValueSatisfying(
                    event -> assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PUBLISHING));
            releaseBroker.countDown();
            publishing.get(10, TimeUnit.SECONDS);
        } finally {
            releaseBroker.countDown();
            pool.shutdownNow();
        }

        capturedMessages.take();
        assertThat(events.findById(EVENT_ID)).hasValueSatisfying(
                event -> assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PUBLISHED));
    }

    private OutboxEventEntity pendingEvent(UUID id, String payload) {
        return OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id).aggregateType("Attempt").aggregateId(UUID.randomUUID())
                .messageKey(id.toString()).eventType("CHALLENGE_COMPLETED").payload(payload)
                .status(OutboxEventStatus.PENDING).createdBy(UUID.fromString(STUDENT_KEY))
                .createdAt(LocalDateTime.now()).attemptCount(0).build();
    }

    private void verifyHistoricalEventRecovery(OutboxEventStatus status, int attemptCount,
            LocalDateTime publishingStartedAt, String messageKey, Runnable publish) throws Exception {
        String historicalPayload = historicalPayload();
        LocalDateTime oldAttempt = LocalDateTime.now().minusMinutes(1);
        events.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(EVENT_ID)
                .aggregateType("Attempt")
                .aggregateId(ATTEMPT_ID)
                .messageKey(messageKey)
                .eventType("CHALLENGE_COMPLETED")
                .payload(historicalPayload)
                .status(status)
                .createdBy(UUID.fromString(STUDENT_KEY))
                .createdAt(oldAttempt.minusHours(1))
                .updatedAt(oldAttempt)
                .publishingStartedAt(publishingStartedAt)
                .attemptCount(attemptCount)
                .lastError(status == OutboxEventStatus.FAILED ? "historical send failure" : null)
                .build());

        publish.run();

        ConsumerRecord<String, String> delivery = capturedMessages.take();
        assertThat(delivery.key()).isEqualTo(messageKey == null ? ATTEMPT_ID.toString() : messageKey);
        assertThat(delivery.value()).isEqualTo(historicalPayload);
        assertThat(events.findById(EVENT_ID)).hasValueSatisfying(event -> {
            assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PUBLISHED);
            assertThat(event.getPayload()).isEqualTo(historicalPayload);
            assertThat(event.getLastError()).isNull();
        });
    }

    private void verifyAcknowledgmentRollbackReplay(Runnable publish) throws Exception {
        String historicalPayload = historicalPayload();
        events.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(EVENT_ID)
                .aggregateType("Attempt")
                .aggregateId(ATTEMPT_ID)
                .messageKey(STUDENT_KEY)
                .eventType("CHALLENGE_COMPLETED")
                .payload(historicalPayload)
                .status(OutboxEventStatus.PENDING)
                .createdBy(UUID.fromString(STUDENT_KEY))
                .createdAt(LocalDateTime.now())
                .attemptCount(0)
                .build());

        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            publish.run();
            throw new IllegalStateException("force rollback after broker acknowledgment");
        })).isInstanceOf(IllegalStateException.class)
                .hasMessage("force rollback after broker acknowledgment");

        ConsumerRecord<String, String> firstDelivery = capturedMessages.take();
        assertThat(firstDelivery.key()).isEqualTo(STUDENT_KEY);
        assertThat(firstDelivery.value()).isEqualTo(historicalPayload);
        assertThat(events.findById(EVENT_ID)).hasValueSatisfying(event -> {
            assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
            assertThat(event.getAttemptCount()).isZero();
            assertThat(event.getPublishedAt()).isNull();
        });

        publish.run();

        ConsumerRecord<String, String> replay = capturedMessages.take();
        assertThat(replay.key()).isEqualTo(STUDENT_KEY);
        assertThat(replay.value()).isEqualTo(historicalPayload);
        assertThat(events.findById(EVENT_ID)).hasValueSatisfying(event -> {
            assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PUBLISHED);
            assertThat(event.getPublishedAt()).isNotNull();
            assertThat(event.getPayload()).isEqualTo(historicalPayload);
        });
    }

    private String historicalPayload() throws IOException {
        return new ClassPathResource("historical/outbox-payload.json")
                .getContentAsString(StandardCharsets.UTF_8);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EnableKafka
    @EntityScan(basePackageClasses = OutboxEventEntity.class)
    @EnableJpaRepositories(basePackageClasses = OutboxEventRepository.class)
    @Import({ClockConfig.class, OutboxPublisher.class, KafkaObserverConfiguration.class})
    static class TestApplication {
    }

    @Configuration(proxyBeanMethods = false)
    static class KafkaObserverConfiguration {
        @Bean
        KafkaTemplate<String, String> kafkaTemplate(ProducerFactory<String, String> producerFactory) {
            return new KafkaTemplate<>(producerFactory);
        }

        @Bean
        CapturedMessages capturedMessages() {
            return new CapturedMessages();
        }
    }

    static class CapturedMessages {
        private final BlockingQueue<ConsumerRecord<String, String>> records = new LinkedBlockingQueue<>();

        @KafkaListener(id = "p7-outbox-observer", topics = TOPIC, groupId = "p7-outbox-observer-test")
        void capture(ConsumerRecord<String, String> record) {
            records.add(record);
        }

        ConsumerRecord<String, String> take() throws InterruptedException {
            ConsumerRecord<String, String> record = records.poll(10, TimeUnit.SECONDS);
            assertThat(record).as("Kafka event should arrive within the test timeout").isNotNull();
            return record;
        }

        ConsumerRecord<String, String> pollOrNull(long millis) throws InterruptedException {
            return records.poll(millis, TimeUnit.MILLISECONDS);
        }

        void clear() {
            records.clear();
        }
    }
}
