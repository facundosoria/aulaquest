package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import ar.edu.utn.frc.tup.p4.repositories.AiCreditOrderRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.AiCreditRefundService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The delivery job also resends unanswered refund requests (tpi-market#375). */
@ExtendWith(MockitoExtension.class)
@DisplayName("AiCreditDeliveryJob: refund resend step")
class AiCreditDeliveryJobRefundTest {

    @Mock
    private AiCreditOrderRepository repository;

    @Mock
    private AiCreditOrderService orderService;

    @Mock
    private AiCreditRefundService refundService;

    @Test
    @DisplayName("each tick resends unanswered refunds after the delivery sweep")
    void tick_resendsAfterDeliveries() {
        AiCreditOrderEntity pending = new AiCreditOrderEntity();
        pending.setLlmOrderId(UUID.randomUUID());
        pending.setHoldId("hld-1");
        when(repository.findByDeliveryStatusAndNextAttemptAtLessThanEqual(eq(AiCreditDeliveryStatus.PENDING),
                any(LocalDateTime.class))).thenReturn(List.of(pending));
        when(refundService.resendUnanswered()).thenReturn(2);

        new AiCreditDeliveryJob(repository, orderService, refundService).retryPendingDeliveries();

        InOrder order = inOrder(orderService, refundService);
        order.verify(orderService).requestDelivery(pending.getLlmOrderId(), "hld-1");
        order.verify(refundService).resendUnanswered();
    }

    @Test
    @DisplayName("a failing resend does not break the tick")
    void failingResend_isContained() {
        when(refundService.resendUnanswered()).thenThrow(new IllegalStateException("db down"));

        new AiCreditDeliveryJob(repository, orderService, refundService).retryPendingDeliveries();

        verify(refundService).resendUnanswered();
    }

    @Test
    @DisplayName("a failing delivery still lets the resend run")
    void failingDelivery_stillResends() {
        AiCreditOrderEntity pending = new AiCreditOrderEntity();
        pending.setLlmOrderId(UUID.randomUUID());
        when(repository.findByDeliveryStatusAndNextAttemptAtLessThanEqual(eq(AiCreditDeliveryStatus.PENDING),
                any(LocalDateTime.class))).thenReturn(List.of(pending));
        org.mockito.Mockito.doThrow(new IllegalStateException("llm down")).when(orderService)
                .requestDelivery(any(), any());

        new AiCreditDeliveryJob(repository, orderService, refundService).retryPendingDeliveries();

        verify(refundService).resendUnanswered();
    }

    @Test
    @DisplayName("without a refund service the job keeps working as before")
    void withoutRefundService() {
        new AiCreditDeliveryJob(repository, orderService).retryPendingDeliveries();

        verify(repository).findByDeliveryStatusAndNextAttemptAtLessThanEqual(eq(AiCreditDeliveryStatus.PENDING),
                any(LocalDateTime.class));
    }
}
