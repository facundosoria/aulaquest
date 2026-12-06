package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.dtos.events.CatalogOfferNoticePayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link MockCatalogEventPublisher} (US-1052 T02). As an
 * {@code @Primary} mock decorator, it always writes the outbox row
 * {@link OutboxCatalogEventPublisher} would, then, after commit, logs with the
 * {@code [MOCK]} prefix and marks that row processed instead of producing to
 * Kafka.
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class MockCatalogEventPublisherTest {

    private static final String TOPIC = "market.events";

    @Mock
    private OutboxCatalogEventPublisher outboxCatalogEventPublisher;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    private ThreadPoolTaskExecutor executor;
    private MockCatalogEventPublisher publisher;

    private ch.qos.logback.classic.Logger publisherLogger;
    private ch.qos.logback.classic.Level originalPublisherLogLevel;

    @BeforeEach
    void setUp() {
        executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("catalog-loopback-test-");
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.initialize();

        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));

        publisher = new MockCatalogEventPublisher(outboxCatalogEventPublisher, new LoopbackDispatcher(executor),
                outboxEventRepository, new TransactionTemplate(transactionManager));

        publisherLogger = (ch.qos.logback.classic.Logger)
                org.slf4j.LoggerFactory.getLogger(MockCatalogEventPublisher.class);
        originalPublisherLogLevel = publisherLogger.getLevel();
        publisherLogger.setLevel(ch.qos.logback.classic.Level.INFO);
    }

    @AfterEach
    void tearDown() {
        publisherLogger.setLevel(originalPublisherLogLevel);
        executor.shutdown();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("publish: writes through OutboxCatalogEventPublisher, then after commit logs [MOCK] "
            + "and marks the row processed")
    void publish_shouldWriteOutboxRow_thenAfterCommitMarkProcessedAndLogMock(CapturedOutput output)
            throws InterruptedException {
        CatalogOfferNoticePayloadDto payload = new CatalogOfferNoticePayloadDto("12", "COURSE_PROG4_2026",
                "TPL_SHIELD_BASIC", "Escudo anti-error", ItemType.SHIELD, 120, Instant.now());
        EventEnvelope<CatalogOfferNoticePayloadDto> envelope =
                EventEnvelope.of("CATALOG_OFFER_PUBLISHED", "market-service", payload);
        OutboxEventEntity row = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(envelope.eventId())
                .aggregateType(OutboxEventEntity.AGGREGATE_OFFER)
                .aggregateId(12L)
                .messageKey("COURSE_PROG4_2026")
                .topic(TOPIC)
                .eventType("CATALOG_OFFER_PUBLISHED")
                .payload("{}")
                .createdAt(Instant.now())
                .processed(false)
                .build();
        when(outboxEventRepository.findById(envelope.eventId())).thenReturn(Optional.of(row));
        TransactionSynchronizationManager.initSynchronization();

        publisher.publish(TOPIC, TestOrganizations.ORG_A, 12L, "COURSE_PROG4_2026", envelope);

        verify(outboxCatalogEventPublisher).publish(TOPIC, TestOrganizations.ORG_A, 12L, "COURSE_PROG4_2026", envelope);
        assertThat(row.isProcessed()).isFalse();

        TransactionSynchronizationUtils.triggerAfterCommit();
        TransactionSynchronizationManager.clearSynchronization();

        awaitDelivery(row);
        assertThat(row.isProcessed()).isTrue();
        assertThat(output.getAll()).contains("[MOCK]").contains("CATALOG_OFFER_PUBLISHED");
    }

    private void awaitDelivery(OutboxEventEntity row) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 2000;
        while (!row.isProcessed() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
    }
}
