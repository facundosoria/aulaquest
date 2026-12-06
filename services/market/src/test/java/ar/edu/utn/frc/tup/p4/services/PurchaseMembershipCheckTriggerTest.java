package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.services.impl.PurchaseMembershipCheckTrigger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * Pruebas unitarias para {@link PurchaseMembershipCheckTrigger} (Task #14242, GitHub #358).
 */
@ExtendWith(MockitoExtension.class)
class PurchaseMembershipCheckTriggerTest {

    private static final Long ORDER_ID = 55L;

    @Mock
    private PurchaseMembershipCheckService checkService;

    private List<Runnable> capturedTasks;
    private TaskExecutor capturingExecutor;
    private PurchaseMembershipCheckTrigger trigger;

    @BeforeEach
    void setUp() {
        capturedTasks = new ArrayList<>();
        capturingExecutor = capturedTasks::add;
        trigger = new PurchaseMembershipCheckTrigger(checkService, capturingExecutor);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clear();
        }
    }

    @Test
    @DisplayName("requestAfterCommit: con sincronización activa espera a afterCommit antes de enviar la tarea al ejecutor")
    void requestAfterCommit_debeEsperarAfterCommit_cuandoSincronizacionActiva() {
        // Given: sincronización de transacciones activa
        TransactionSynchronizationManager.initSynchronization();
        try {
            // When: se solicita revalidación
            trigger.requestAfterCommit(ORDER_ID);

            // Then: ninguna tarea enviada aún al ejecutor
            assertThat(capturedTasks).isEmpty();

            // When: la transacción ejecuta afterCommit
            List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
            assertThat(syncs).hasSize(1);
            syncs.get(0).afterCommit();

            // Then: exactamente una tarea enviada al ejecutor y llama al servicio
            assertThat(capturedTasks).hasSize(1);
            capturedTasks.get(0).run();
            verify(checkService).checkAndConfirm(ORDER_ID);
        } finally {
            TransactionSynchronizationManager.clear();
        }
    }

    @Test
    @DisplayName("requestAfterCommit: sin sincronización activa envía la tarea inmediatamente al ejecutor")
    void requestAfterCommit_debeEnviarInmediatamente_cuandoNoHaySincronizacionActiva() {
        // Given: sin sincronización activa
        assertThat(TransactionSynchronizationManager.isSynchronizationActive()).isFalse();

        // When: se solicita revalidación
        trigger.requestAfterCommit(ORDER_ID);

        // Then: se envía directamente al ejecutor
        assertThat(capturedTasks).hasSize(1);
        capturedTasks.get(0).run();
        verify(checkService).checkAndConfirm(ORDER_ID);
    }

    @Test
    @DisplayName("requestAfterCommit: captura y silencia TaskRejectedException cuando la cola del ejecutor está llena")
    void requestAfterCommit_debeSilenciarTaskRejectedException_cuandoColaLlena() {
        // Given: ejecutor que rechaza la tarea
        TaskExecutor rejectingExecutor = mock(TaskExecutor.class);
        doThrow(new TaskRejectedException("Executor queue full"))
                .when(rejectingExecutor).execute(org.mockito.ArgumentMatchers.any(Runnable.class));

        PurchaseMembershipCheckTrigger triggerWithRejectingPool =
                new PurchaseMembershipCheckTrigger(checkService, rejectingExecutor);

        // When & Then: no propaga la excepción al llamador
        assertThatCode(() -> triggerWithRejectingPool.requestAfterCommit(ORDER_ID))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("runSafely: no propaga RuntimeException lanzada por el servicio durante la ejecución asíncrona")
    void runSafely_noDebePropagarRuntimeException_cuandoServicioFalla() {
        // Given: servicio que falla con RuntimeException
        doThrow(new RuntimeException("Falla en Cursos o BD")).when(checkService).checkAndConfirm(ORDER_ID);

        // When: se solicita y se despacha la tarea
        trigger.requestAfterCommit(ORDER_ID);
        assertThat(capturedTasks).hasSize(1);

        // Then: la ejecución del runnable no propaga la excepción
        assertThatCode(() -> capturedTasks.get(0).run())
                .doesNotThrowAnyException();
    }
}
