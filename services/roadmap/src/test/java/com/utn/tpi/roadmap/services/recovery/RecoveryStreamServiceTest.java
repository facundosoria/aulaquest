package com.utn.tpi.roadmap.services.recovery;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Los eventos SSE que se publican dentro de una transacción salen recién al
 * confirmarla: si la escritura falla, los clientes no ven un estado que no quedó.
 */
@DisplayName("SSE de recuperación · envío al confirmar")
class RecoveryStreamServiceTest {

    private final UUID courseCohortId = UUID.randomUUID();

    private RecoveryStreamService service;

    private SseEmitter emitter;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        service = new RecoveryStreamService(new ObjectMapper());
        emitter = mock(SseEmitter.class);
        Map<UUID, List<SseEmitter>> emitters =
                (Map<UUID, List<SseEmitter>>) ReflectionTestUtils.getField(service, "emitters");
        emitters.put(courseCohortId, new CopyOnWriteArrayList<>(List.of(emitter)));
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("dentro de una transacción no envía nada hasta el commit")
    void publish_shouldWaitForTheCommit() throws Exception {
        TransactionSynchronizationManager.initSynchronization();

        service.publish(courseCohortId, "recovery_job_updated", Map.of("status", "DONE"));
        verify(emitter, never()).send(any(SseEmitter.SseEventBuilder.class));

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        verify(emitter).send(any(SseEmitter.SseEventBuilder.class));
    }

    @Test
    @DisplayName("si la transacción se deshace, el evento no sale")
    void publish_shouldDropTheEvent_whenTheTransactionRollsBack() throws Exception {
        TransactionSynchronizationManager.initSynchronization();

        service.publish(courseCohortId, "recovery_job_updated", Map.of("status", "DONE"));
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        verify(emitter, never()).send(any(SseEmitter.SseEventBuilder.class));
    }

    @Test
    @DisplayName("sin transacción envía en el acto")
    void publish_shouldSendRightAway_withoutATransaction() throws Exception {
        service.publish(courseCohortId, "recovery_job_updated", Map.of("status", "DONE"));

        verify(emitter).send(any(SseEmitter.SseEventBuilder.class));
    }
}
