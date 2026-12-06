package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.dtos.events.ItemRevokeRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Delivery is queued only after commit and never implies remote revocation.
 */
class MockItemRevokeClientTest {

    private final OutboxItemRevokeClient delegate = mock(OutboxItemRevokeClient.class);
    private final OutboxEventRepository repository = mock(OutboxEventRepository.class);
    private final TransactionTemplate transaction = mock(TransactionTemplate.class);
    private final ar.edu.utn.frc.tup.p4.listeners.AccountingItemRevocationEventHandler revocationEventHandler =
            mock(ar.edu.utn.frc.tup.p4.listeners.AccountingItemRevocationEventHandler.class);
    private final List<Runnable> deliveries = new ArrayList<>();
    private final MockItemRevokeClient client = new MockItemRevokeClient(delegate,
            new LoopbackDispatcher(deliveries::add), repository, transaction, revocationEventHandler);

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void shouldPersistBeforePostCommitDelivery() {
        SagaRouting routing = new SagaRouting(42L, "student-1", TestOrganizations.ORG_A);
        ItemRevokeRequestedPayloadDto request = request();
        UUID eventId = UUID.randomUUID();
        OutboxEventEntity row = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A).id(eventId).processed(false).build();
        when(delegate.append(routing, request)).thenReturn(eventId);
        when(repository.findById(eventId)).thenReturn(Optional.of(row));
        doAnswer(invocation -> {
            java.util.function.Consumer<org.springframework.transaction.TransactionStatus> callback =
                    invocation.getArgument(0);
            callback.accept(null);
            return null;
        }).when(transaction).executeWithoutResult(any());
        TransactionSynchronizationManager.initSynchronization();

        client.requestRevoke(routing, request);

        verify(delegate).append(routing, request);
        assertThat(deliveries).isEmpty();
        verifyNoInteractions(repository);
        TransactionSynchronizationUtils.triggerAfterCommit();
        assertThat(deliveries).hasSize(1);
        assertThat(row.isProcessed()).isFalse();
        deliveries.getFirst().run();
        assertThat(row.isProcessed()).isTrue();
        verify(repository).save(row);
    }

    @Test
    void shouldNotDeliverAfterTransactionRollback() {
        SagaRouting routing = new SagaRouting(42L, "student-1", TestOrganizations.ORG_A);
        ItemRevokeRequestedPayloadDto request = request();
        when(delegate.append(routing, request)).thenReturn(UUID.randomUUID());
        TransactionSynchronizationManager.initSynchronization();

        client.requestRevoke(routing, request);
        TransactionSynchronizationUtils.triggerAfterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);

        assertThat(deliveries).isEmpty();
        verifyNoInteractions(repository, transaction);
    }

    @Test
    void shouldDeliverItemRevokedWithPositiveCount_whenRegularRevocation() {
        SagaRouting routing = new SagaRouting(42L, "student-1", TestOrganizations.ORG_A);
        ItemRevokeRequestedPayloadDto request = request("student-1");
        UUID eventId = UUID.randomUUID();
        OutboxEventEntity row = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A).id(eventId).processed(false).build();
        when(delegate.append(routing, request)).thenReturn(eventId);
        when(repository.findById(eventId)).thenReturn(Optional.of(row));
        doAnswer(invocation -> {
            java.util.function.Consumer<org.springframework.transaction.TransactionStatus> callback =
                    invocation.getArgument(0);
            callback.accept(null);
            return null;
        }).when(transaction).executeWithoutResult(any());
        TransactionSynchronizationManager.initSynchronization();

        client.requestRevoke(routing, request);
        TransactionSynchronizationUtils.triggerAfterCommit();

        deliveries.getFirst().run();
        verify(revocationEventHandler).handleItemRevoked(org.mockito.ArgumentMatchers.argThat(
                reply -> TestOrganizations.ORG_A.equals(reply.organizationId())));
    }

    @Test
    void shouldDeliverItemRevokedWithZeroCount_whenNothingToRevokeSentinelStudent() {
        SagaRouting routing = new SagaRouting(42L, MockItemRevokeClient.ITEM_REVOKED_NOTHING_STUDENT_ID, TestOrganizations.ORG_A);
        ItemRevokeRequestedPayloadDto request = request(MockItemRevokeClient.ITEM_REVOKED_NOTHING_STUDENT_ID);
        UUID eventId = UUID.randomUUID();
        OutboxEventEntity row = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A).id(eventId).processed(false).build();
        when(delegate.append(routing, request)).thenReturn(eventId);
        when(repository.findById(eventId)).thenReturn(Optional.of(row));
        doAnswer(invocation -> {
            java.util.function.Consumer<org.springframework.transaction.TransactionStatus> callback =
                    invocation.getArgument(0);
            callback.accept(null);
            return null;
        }).when(transaction).executeWithoutResult(any());
        TransactionSynchronizationManager.initSynchronization();

        client.requestRevoke(routing, request);
        TransactionSynchronizationUtils.triggerAfterCommit();

        deliveries.getFirst().run();
        verify(revocationEventHandler).handleItemRevoked(org.mockito.ArgumentMatchers.argThat(
                reply -> TestOrganizations.ORG_A.equals(reply.organizationId())));
    }

    @Test
    void shouldDeliverItemRevokeFailed_whenRevokeFailedSentinelStudent() {
        SagaRouting routing = new SagaRouting(42L, MockItemRevokeClient.ITEM_REVOKE_FAILED_STUDENT_ID, TestOrganizations.ORG_A);
        ItemRevokeRequestedPayloadDto request = request(MockItemRevokeClient.ITEM_REVOKE_FAILED_STUDENT_ID);
        UUID eventId = UUID.randomUUID();
        OutboxEventEntity row = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A).id(eventId).processed(false).build();
        when(delegate.append(routing, request)).thenReturn(eventId);
        when(repository.findById(eventId)).thenReturn(Optional.of(row));
        doAnswer(invocation -> {
            java.util.function.Consumer<org.springframework.transaction.TransactionStatus> callback =
                    invocation.getArgument(0);
            callback.accept(null);
            return null;
        }).when(transaction).executeWithoutResult(any());
        TransactionSynchronizationManager.initSynchronization();

        client.requestRevoke(routing, request);
        TransactionSynchronizationUtils.triggerAfterCommit();

        deliveries.getFirst().run();
        verify(revocationEventHandler).handleItemRevokeFailed(org.mockito.ArgumentMatchers.argThat(
                reply -> TestOrganizations.ORG_A.equals(reply.organizationId())));
    }

    private static ItemRevokeRequestedPayloadDto request() {
        return request("student-1");
    }

    private static ItemRevokeRequestedPayloadDto request(String studentId) {
        return new ItemRevokeRequestedPayloadDto(null, "12345678-1234-4234-8234-123456789abc",
                studentId, "course-1", "PURCHASE_NOT_COMPLETED");
    }
}
