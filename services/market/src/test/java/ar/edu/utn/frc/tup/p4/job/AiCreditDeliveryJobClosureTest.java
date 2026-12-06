package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.configs.AiCreditsProperties;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditRefundStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.repositories.AiCreditOrderRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.AiCreditRefundService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tests the order closure step of {@link AiCreditDeliveryJob} (tpi-llm#434, tpi-market#375).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("AiCreditDeliveryJob: order closure step")
class AiCreditDeliveryJobClosureTest {

    @Mock
    private AiCreditOrderRepository repository;

    @Mock
    private AiCreditOrderService orderService;

    @Mock
    private AiCreditRefundService refundService;

    @Test
    @DisplayName("with closure flag disabled (default), no closures are processed")
    void tick_closureDisabled_skipsClosures() {
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.getClosure().setEnabled(false);

        AiCreditDeliveryJob job = new AiCreditDeliveryJob(repository, orderService, refundService, properties);
        job.retryPendingDeliveries();

        verify(repository, never()).findByRefundStatusAndReservationStatusNot(any(), any());
        verify(orderService, never()).closeOrder(any());
    }

    @Test
    @DisplayName("with closure flag enabled, pending CLOSURE_REQUIRED orders are closed")
    void tick_closureEnabled_processesPendingClosures() {
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.getClosure().setEnabled(true);

        UUID orderId = UUID.randomUUID();
        AiCreditOrderEntity candidate = new AiCreditOrderEntity();
        candidate.setLlmOrderId(orderId);
        candidate.setRefundStatus(AiCreditRefundStatus.CLOSURE_REQUIRED);
        candidate.setReservationStatus(AiCreditReservationStatus.RESERVED);

        when(repository.findByRefundStatusAndReservationStatusNot(
                AiCreditRefundStatus.CLOSURE_REQUIRED,
                AiCreditReservationStatus.RECONCILIATION_REQUIRED))
                .thenReturn(List.of(candidate));

        AiCreditDeliveryJob job = new AiCreditDeliveryJob(repository, orderService, refundService, properties);
        job.retryPendingDeliveries();

        verify(orderService).closeOrder(orderId);
    }

    @Test
    @DisplayName("closure error on one candidate does not stop other candidates or job tick")
    void tick_closureError_isContained() {
        AiCreditsProperties properties = new AiCreditsProperties();
        properties.getClosure().setEnabled(true);

        UUID order1 = UUID.randomUUID();
        UUID order2 = UUID.randomUUID();

        AiCreditOrderEntity e1 = new AiCreditOrderEntity();
        e1.setLlmOrderId(order1);
        AiCreditOrderEntity e2 = new AiCreditOrderEntity();
        e2.setLlmOrderId(order2);

        when(repository.findByRefundStatusAndReservationStatusNot(
                AiCreditRefundStatus.CLOSURE_REQUIRED,
                AiCreditReservationStatus.RECONCILIATION_REQUIRED))
                .thenReturn(List.of(e1, e2));

        doThrow(new RuntimeException("LLM timeout")).when(orderService).closeOrder(order1);

        AiCreditDeliveryJob job = new AiCreditDeliveryJob(repository, orderService, refundService, properties);
        job.retryPendingDeliveries();

        verify(orderService).closeOrder(order1);
        verify(orderService).closeOrder(order2);
    }
}
