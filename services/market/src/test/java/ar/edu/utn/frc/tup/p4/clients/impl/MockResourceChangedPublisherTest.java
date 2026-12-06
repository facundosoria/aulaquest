package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.dtos.events.ResourceChangedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link MockResourceChangedPublisher} (tpi-market#445): the
 * row is written through the delegate and marked processed after commit; a
 * deduped call delivers nothing.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("MockResourceChangedPublisher: loopback delivery of RESOURCE_CHANGED")
class MockResourceChangedPublisherTest {

    private static final String COURSE = "cohort-a";
    private static final ResourceChangedPayloadDto PAYLOAD =
            ResourceChangedPayloadDto.forCourseStaff("market.chests", COURSE, "chest_id", 12L);

    @Mock
    private OutboxResourceChangedPublisher delegate;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    private ThreadPoolTaskExecutor executor;
    private MockResourceChangedPublisher publisher;

    @BeforeEach
    void setUp() {
        executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("resource-loopback-test-");
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.initialize();
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        publisher = new MockResourceChangedPublisher(delegate, new LoopbackDispatcher(executor),
                outboxEventRepository, new TransactionTemplate(transactionManager));
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown() {
        executor.shutdown();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("publish: writes through the delegate, then after commit marks the row processed")
    void publish_marksRowProcessedAfterCommit() throws InterruptedException {
        UUID rowId = UUID.randomUUID();
        OutboxEventEntity row = OutboxEventEntity.builder().id(rowId).organizationId(TestOrganizations.ORG_A)
                .aggregateType(OutboxEventEntity.AGGREGATE_RESOURCE_CHANGED).aggregateId(12L).messageKey(COURSE)
                .topic("market.events").eventType("RESOURCE_CHANGED").payload("{}").createdAt(Instant.now())
                .processed(false).build();
        when(delegate.publish(TestOrganizations.ORG_A, COURSE, 12L, PAYLOAD)).thenReturn(Optional.of(rowId));
        when(outboxEventRepository.findById(rowId)).thenReturn(Optional.of(row));

        Optional<UUID> result = publisher.publish(TestOrganizations.ORG_A, COURSE, 12L, PAYLOAD);

        assertThat(result).contains(rowId);
        assertThat(row.isProcessed()).isFalse();
        TransactionSynchronizationUtils.triggerAfterCommit();
        awaitProcessed(row);
        assertThat(row.isProcessed()).isTrue();
        assertThat(row.getProcessedAt()).isNotNull();
    }

    @Test
    @DisplayName("publish: a deduped call registers no delivery")
    void publish_deduped_deliversNothing() {
        when(delegate.publish(TestOrganizations.ORG_A, COURSE, 12L, PAYLOAD)).thenReturn(Optional.empty());

        Optional<UUID> result = publisher.publish(TestOrganizations.ORG_A, COURSE, 12L, PAYLOAD);

        assertThat(result).isEmpty();
        assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
        verifyNoInteractions(outboxEventRepository);
    }

    private static void awaitProcessed(OutboxEventEntity row) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 2000;
        while (!row.isProcessed() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
    }
}
