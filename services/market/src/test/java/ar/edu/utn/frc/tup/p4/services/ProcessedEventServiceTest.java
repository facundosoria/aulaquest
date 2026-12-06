package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.ProcessedEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.impl.ProcessedEventServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit test for {@link ProcessedEventServiceImpl} (US-138 T07, design KD7;
 * saga-messaging spec: "Idempotent consumption by eventId"), keyed by organization and consumer
 * (identity adoption, B3). Requires an active transaction; the first mark persists and returns
 * {@code true}, a duplicate returns {@code false} without persisting, and a concurrent duplicate
 * hitting the primary key at flush time propagates (the caller's transaction rolls back; the
 * redelivery short-circuits on the next check).
 */
@ExtendWith(MockitoExtension.class)
class ProcessedEventServiceTest {

    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final String EVENT_TYPE = "HOLD_CREATED";
    private static final String CONSUMER = ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS;
    private static final ProcessedEventEntity.Key KEY_A = new ProcessedEventEntity.Key(ORG_A, CONSUMER, EVENT_ID);

    @Mock
    private ProcessedEventRepository processedEventRepository;

    private ProcessedEventServiceImpl processedEventService;

    @BeforeEach
    void setUp() {
        processedEventService = new ProcessedEventServiceImpl(processedEventRepository);
    }

    @AfterEach
    void clearTransactionFlag() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    @DisplayName("markProcessed: no active transaction throws IllegalStateException")
    void markProcessed_shouldThrowIllegalStateException_whenNoActiveTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(false);

        assertThrows(IllegalStateException.class,
                () -> processedEventService.markProcessed(ORG_A, CONSUMER, EVENT_ID, EVENT_TYPE));
    }

    @Test
    @DisplayName("markProcessed: first call persists the dedupe row of its organization and consumer, and returns true")
    void markProcessed_shouldPersistAndReturnTrue_whenNotYetRecorded() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(processedEventRepository.existsById(KEY_A)).thenReturn(false);

        boolean result = processedEventService.markProcessed(ORG_A, CONSUMER, EVENT_ID, EVENT_TYPE);

        assertThat(result).isTrue();
        ArgumentCaptor<ProcessedEventEntity> saved = ArgumentCaptor.forClass(ProcessedEventEntity.class);
        verify(processedEventRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getOrganizationId()).isEqualTo(ORG_A);
        assertThat(saved.getValue().getConsumer()).isEqualTo(CONSUMER);
        assertThat(saved.getValue().getEventId()).isEqualTo(EVENT_ID);
        assertThat(saved.getValue().getEventType()).isEqualTo(EVENT_TYPE);
        assertThat(saved.getValue().getProcessedAt()).isNotNull();
    }

    @Test
    @DisplayName("markProcessed: an already-recorded key returns false without persisting")
    void markProcessed_shouldReturnFalse_whenAlreadyRecorded() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(processedEventRepository.existsById(KEY_A)).thenReturn(true);

        boolean result = processedEventService.markProcessed(ORG_A, CONSUMER, EVENT_ID, EVENT_TYPE);

        assertThat(result).isFalse();
        verify(processedEventRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("markProcessed: the same eventId recorded for another organization or consumer is not a duplicate")
    void markProcessed_shouldCheckTheKeyOfItsOwnOrganizationAndConsumer() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(processedEventRepository.existsById(KEY_A)).thenReturn(true);
        when(processedEventRepository.existsById(new ProcessedEventEntity.Key(ORG_B, CONSUMER, EVENT_ID)))
                .thenReturn(false);
        when(processedEventRepository.existsById(new ProcessedEventEntity.Key(
                ORG_A, ProcessedEventService.CONSUMER_COURSES_EVENTS, EVENT_ID))).thenReturn(false);

        assertThat(processedEventService.markProcessed(ORG_A, CONSUMER, EVENT_ID, EVENT_TYPE)).isFalse();
        assertThat(processedEventService.markProcessed(ORG_B, CONSUMER, EVENT_ID, EVENT_TYPE)).isTrue();
        assertThat(processedEventService.markProcessed(ORG_A, ProcessedEventService.CONSUMER_COURSES_EVENTS,
                EVENT_ID, EVENT_TYPE)).isTrue();
    }

    @Test
    @DisplayName("markProcessed: an event without organization or consumer is refused, never recorded")
    void markProcessed_shouldRefuseAMissingOrganizationOrConsumer() {
        TransactionSynchronizationManager.setActualTransactionActive(true);

        assertThatThrownBy(() -> processedEventService.markProcessed(null, CONSUMER, EVENT_ID, EVENT_TYPE))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> processedEventService.markProcessed(ORG_A, null, EVENT_ID, EVENT_TYPE))
                .isInstanceOf(NullPointerException.class);

        verify(processedEventRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("markProcessed: a concurrent duplicate hitting the primary key at flush propagates, rolling back")
    void markProcessed_shouldPropagate_whenConcurrentDuplicateHitsPrimaryKey() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(processedEventRepository.existsById(KEY_A)).thenReturn(false);
        when(processedEventRepository.saveAndFlush(any(ProcessedEventEntity.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        assertThatThrownBy(() -> processedEventService.markProcessed(ORG_A, CONSUMER, EVENT_ID, EVENT_TYPE))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("markProcessed: the next check after a rolled-back duplicate returns false")
    void markProcessed_shouldReturnFalse_onNextCheckAfterRolledBackDuplicate() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        when(processedEventRepository.existsById(KEY_A)).thenReturn(true);

        boolean result = processedEventService.markProcessed(ORG_A, CONSUMER, EVENT_ID, EVENT_TYPE);

        assertThat(result).isFalse();
        verify(processedEventRepository, never()).saveAndFlush(any());
    }
}
