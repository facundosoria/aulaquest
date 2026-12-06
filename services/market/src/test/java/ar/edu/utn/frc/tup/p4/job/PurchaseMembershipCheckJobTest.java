package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.services.PurchaseMembershipCheckService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Pruebas unitarias para {@link PurchaseMembershipCheckJob} (Task #14242, GitHub #358).
 */
@ExtendWith(MockitoExtension.class)
class PurchaseMembershipCheckJobTest {

    @Mock
    private PurchaseMembershipCheckService purchaseMembershipCheckService;

    private PurchaseMembershipCheckJob job;

    @BeforeEach
    void setUp() {
        job = new PurchaseMembershipCheckJob(purchaseMembershipCheckService);
    }

    @Test
    @DisplayName("checkPendingOrders: delega en processPending exactamente una vez")
    void checkPendingOrders_debeDelegarEnProcessPendingExactamenteUnaVez() {
        // When: el scheduler ejecuta el job
        job.checkPendingOrders();

        // Then: delega en processPending
        verify(purchaseMembershipCheckService, times(1)).processPending();
    }

    @Test
    @DisplayName("checkPendingOrders: silencia RuntimeException lanzada por el servicio para no interrumpir el scheduler")
    void checkPendingOrders_debeSilenciarRuntimeException_cuandoServicioFalla() {
        // Given: el servicio lanza una excepción en tiempo de ejecución
        doThrow(new RuntimeException("Error temporal de conexión"))
                .when(purchaseMembershipCheckService).processPending();

        // When & Then: no propaga la excepción
        assertThatCode(() -> job.checkPendingOrders())
                .doesNotThrowAnyException();

        verify(purchaseMembershipCheckService, times(1)).processPending();
    }
}
