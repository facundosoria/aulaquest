package ar.edu.utn.frc.tup.p4.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.outbox.controller.OutboxAdminController;
import ar.edu.utn.frc.tup.p4.outbox.service.FailedOutboxEventsQuery;
import ar.edu.utn.frc.tup.p4.outbox.service.OutboxPurgeService;
import ar.edu.utn.frc.tup.p4.outbox.service.OutboxPurgeSettings;
import ar.edu.utn.frc.tup.p4.platform.config.ClockConfig;
import ar.edu.utn.frc.tup.p4.platform.config.CorrectionSignatureFilter;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.platform.web.EngineAuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.platform.web.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;

/** Verifies automatic retry through committed PostgreSQL state, Kafka, and the admin HTTP route. */
@EmbeddedKafka(partitions = 1, topics = OutboxRetryPostgresHttpIntegrationTest.TOPIC,
        bootstrapServersProperty = "spring.kafka.bootstrap-servers")
@SpringBootTest(classes = OutboxRetryPostgresHttpIntegrationTest.TestApplication.class, properties = {
    "app.outbox.publisher-enabled=true",
    "app.kafka.topic.results=" + OutboxRetryPostgresHttpIntegrationTest.TOPIC,
    "spring.kafka.consumer.auto-offset-reset=earliest",
    "spring.jpa.show-sql=false",
    "spring.flyway.enabled=true",
    "spring.jpa.hibernate.ddl-auto=validate",
    "eureka.client.enabled=false"
})
@AutoConfigureMockMvc
class OutboxRetryPostgresHttpIntegrationTest {
    static final String TOPIC = "p7-outbox-retry-e2e";
    private static final String FAILED_PATH = "/api/engine-challenge/admin/outbox/failed";
    private static final Instant START = Instant.parse("2026-10-09T12:00:00Z");
    private static final UUID ADMIN = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID RECOVERED_ID = UUID.fromString("20000000-0000-0000-0000-000000000011");
    private static final UUID FAILED_ID = UUID.fromString("20000000-0000-0000-0000-000000000012");
    private static final String RECOVERED_PAYLOAD = "{\"eventId\":\"20000000-0000-0000-0000-000000000011\"}";
    private static final String FAILED_PAYLOAD = "{\"eventId\":\"20000000-0000-0000-0000-000000000012\"}";

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(OutboxRetryPostgresHttpIntegrationTest.class);

    @Autowired
    private OutboxEventRepository events;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private MockMvc http;
    @Autowired
    private KafkaListenerEndpointRegistry listenerRegistry;
    @Autowired
    private DeliveryObserver deliveryObserver;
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
    void clearStateAndWaitForKafkaAssignment() throws Exception {
        events.deleteAll();
        deliveryObserver.clear();
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("p7-retry-observer"), 1);
    }

    @Test
    void recoversAfterTwoFailuresOnlyAtTheBackoffBoundary() throws Exception {
        MutableClock clock = new MutableClock(START);
        OutboxPublisher retryPublisher = new OutboxPublisher(events, kafka, clock, transactionManager, TOPIC);
        AtomicInteger recoveredSends = new AtomicInteger();
        doAnswer(invocation -> {
            if (recoveredSends.incrementAndGet() <= 2) {
                return CompletableFuture.failedFuture(new TimeoutException("broker unavailable"));
            }
            return invocation.callRealMethod();
        }).when(kafka).send(OutboxRecords.to(TOPIC));

        events.saveAndFlush(pendingEvent(RECOVERED_ID, RECOVERED_PAYLOAD, clock));
        for (int attempt = 1; attempt <= 2; attempt++) {
            retryPublisher.publishPendingEvents();
            assertPending(RECOVERED_ID, attempt);
            assertThat(recoveredSends).hasValue(attempt);
            retryPublisher.publishPendingEvents();
            assertThat(recoveredSends).hasValue(attempt);
            Duration backoff = Duration.ofSeconds(OutboxPublisher.calculateBackoffSeconds(attempt));
            clock.advance(backoff.minusNanos(1_000));
            retryPublisher.publishPendingEvents();
            assertThat(recoveredSends).hasValue(attempt);
            clock.advance(Duration.ofNanos(1_000));
        }
        retryPublisher.publishPendingEvents();
        assertThat(recoveredSends).hasValue(3);
        ConsumerRecord<String, String> delivered = deliveryObserver.take();
        assertThat(delivered.key()).isEqualTo(RECOVERED_ID.toString());
        assertThat(delivered.value()).isEqualTo(RECOVERED_PAYLOAD);
        assertThat(events.findById(RECOVERED_ID)).hasValueSatisfying(event -> {
            assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PUBLISHED);
            assertThat(event.getAttemptCount()).isEqualTo(2);
            assertThat(event.getLastError()).isNull();
            assertThat(event.getPublishedAt()).isNotNull();
        });
    }

    @Test
    void failuresNeverMakeAnEventPermanent() throws Exception {
        MutableClock clock = new MutableClock(START);
        OutboxPublisher retryPublisher = new OutboxPublisher(events, kafka, clock, transactionManager, TOPIC);
        AtomicInteger failedSends = new AtomicInteger();
        doAnswer(invocation -> {
            failedSends.incrementAndGet();
            return CompletableFuture.failedFuture(new TimeoutException("broker unavailable"));
        }).when(kafka).send(OutboxRecords.to(TOPIC));
        events.saveAndFlush(pendingEvent(FAILED_ID, FAILED_PAYLOAD, clock));
        int rounds = OutboxPublisher.ALERT_THRESHOLD + 2;
        for (int attempt = 1; attempt <= rounds; attempt++) {
            retryPublisher.publishPendingEvents();
            int completedAttempts = attempt;
            assertThat(events.findById(FAILED_ID)).hasValueSatisfying(event -> {
                assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
                assertThat(event.getAttemptCount()).isEqualTo(completedAttempts);
                assertThat(event.getLastError()).contains("broker unavailable");
                assertThat(event.getPublishedAt()).isNull();
            });
            retryPublisher.publishPendingEvents();
            assertThat(failedSends).hasValue(attempt);
            clock.advance(Duration.ofSeconds(OutboxPublisher.calculateBackoffSeconds(attempt)));
        }
        assertThat(deliveryObserver.poll()).isNull();
        http.perform(get(FAILED_PATH).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, ADMIN.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total_elements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(FAILED_ID.toString()))
                .andExpect(jsonPath("$.content[0].attempt_count").value(rounds));
    }

    private void assertPending(UUID id, int attempts) {
        assertThat(events.findById(id)).hasValueSatisfying(event -> {
            assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
            assertThat(event.getAttemptCount()).isEqualTo(attempts);
            assertThat(event.getLastError()).contains("broker unavailable");
            assertThat(event.getPublishedAt()).isNull();
        });
    }

    private OutboxEventEntity pendingEvent(UUID id, String payload, Clock clock) {
        return OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id).aggregateType("Attempt").aggregateId(id)
                .messageKey(id.toString()).eventType("CHALLENGE_COMPLETED").payload(payload)
                .status(OutboxEventStatus.PENDING).createdBy(ADMIN)
                .createdAt(LocalDateTime.now(clock)).attemptCount(0).build();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EnableKafka
    @EntityScan(basePackageClasses = OutboxEventEntity.class)
    @EnableJpaRepositories(basePackageClasses = OutboxEventRepository.class)
    @Import({OutboxPublisher.class, OutboxAdminController.class, FailedOutboxEventsQuery.class,
            OutboxPurgeSettings.class, OutboxPurgeService.class, ClockConfig.class, SecurityConfig.class,
            GatewayIdentityFilter.class, CorrectionSignatureFilter.class, ProblemDetailsFactory.class,
            GlobalExceptionHandler.class, EngineAuthzProblemFactory.class, KafkaObserverConfiguration.class})
    static class TestApplication {
    }

    @Configuration(proxyBeanMethods = false)
    static class KafkaObserverConfiguration {
        @Bean
        KafkaTemplate<String, String> kafkaTemplate(ProducerFactory<String, String> producerFactory) {
            return new KafkaTemplate<>(producerFactory);
        }

        @Bean
        DeliveryObserver deliveryObserver() {
            return new DeliveryObserver();
        }
    }

    static class DeliveryObserver {
        private final BlockingQueue<ConsumerRecord<String, String>> records = new LinkedBlockingQueue<>();

        @KafkaListener(id = "p7-retry-observer", topics = TOPIC, groupId = "p7-retry-observer-test")
        void capture(ConsumerRecord<String, String> record) {
            records.add(record);
        }

        ConsumerRecord<String, String> take() throws InterruptedException {
            ConsumerRecord<String, String> record = records.poll(10, TimeUnit.SECONDS);
            assertThat(record).isNotNull();
            return record;
        }

        ConsumerRecord<String, String> poll() {
            return records.poll();
        }

        void clear() {
            records.clear();
        }
    }

    static class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant initial) {
            now = initial;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(now, zone);
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
