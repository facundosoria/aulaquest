package ar.edu.utn.frc.tup.p4.job;

import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.repositories.AiCreditOrderRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link AiCreditDeliveryJob}.
 */
@ExtendWith(MockitoExtension.class)
class AiCreditDeliveryJobTest {

    @Mock
    private AiCreditOrderRepository aiCreditOrderRepository;

    @Mock
    private AiCreditOrderService aiCreditOrderService;

    private AiCreditDeliveryJob job;

    @BeforeEach
    void setUp() {
        job = new AiCreditDeliveryJob(aiCreditOrderRepository, aiCreditOrderService);
    }

    @Test
    @DisplayName("retries pending deliveries found before current timestamp")
    void retryPendingDeliveries_shouldProcessAllPendingOrders() {
        UUID orderId1 = UUID.randomUUID();
        UUID orderId2 = UUID.randomUUID();
        String holdId1 = "hld-001";
        String holdId2 = "hld-002";

        AiCreditOrderEntity entity1 = new AiCreditOrderEntity();
        entity1.setLlmOrderId(orderId1);
        entity1.setHoldId(holdId1);

        AiCreditOrderEntity entity2 = new AiCreditOrderEntity();
        entity2.setLlmOrderId(orderId2);
        entity2.setHoldId(holdId2);

        when(aiCreditOrderRepository.findByDeliveryStatusAndNextAttemptAtLessThanEqual(
                eq(AiCreditDeliveryStatus.PENDING), any(LocalDateTime.class)))
                .thenReturn(List.of(entity1, entity2));

        job.retryPendingDeliveries();

        verify(aiCreditOrderService, times(1)).requestDelivery(orderId1, holdId1);
        verify(aiCreditOrderService, times(1)).requestDelivery(orderId2, holdId2);
    }

    @Test
    @DisplayName("continues processing remaining orders when one delivery retry fails with exception")
    void retryPendingDeliveries_shouldContinueOnIndividualError() {
        UUID orderId1 = UUID.randomUUID();
        UUID orderId2 = UUID.randomUUID();
        String holdId1 = "hld-001";
        String holdId2 = "hld-002";

        AiCreditOrderEntity entity1 = new AiCreditOrderEntity();
        entity1.setLlmOrderId(orderId1);
        entity1.setHoldId(holdId1);

        AiCreditOrderEntity entity2 = new AiCreditOrderEntity();
        entity2.setLlmOrderId(orderId2);
        entity2.setHoldId(holdId2);

        when(aiCreditOrderRepository.findByDeliveryStatusAndNextAttemptAtLessThanEqual(
                eq(AiCreditDeliveryStatus.PENDING), any(LocalDateTime.class)))
                .thenReturn(List.of(entity1, entity2));

        doThrow(new RuntimeException("Delivery failed"))
                .when(aiCreditOrderService).requestDelivery(orderId1, holdId1);

        job.retryPendingDeliveries();

        verify(aiCreditOrderService, times(1)).requestDelivery(orderId1, holdId1);
        verify(aiCreditOrderService, times(1)).requestDelivery(orderId2, holdId2);
    }

    @Test
    @DisplayName("swallows exception when repository sweep fails")
    void retryPendingDeliveries_shouldSwallowsRepositoryException() {
        when(aiCreditOrderRepository.findByDeliveryStatusAndNextAttemptAtLessThanEqual(
                eq(AiCreditDeliveryStatus.PENDING), any(LocalDateTime.class)))
                .thenThrow(new RuntimeException("DB unavailable"));

        job.retryPendingDeliveries();

        verify(aiCreditOrderService, never()).requestDelivery(any(), any());
    }

    @Test
    @DisplayName("retries pending cancellations found before current timestamp")
    void retryPendingDeliveries_shouldProcessAllPendingCancellations() {
        UUID orderId1 = UUID.randomUUID();
        UUID orderId2 = UUID.randomUUID();
        String holdId1 = "hld-001";
        String holdId2 = "hld-002";

        AiCreditOrderEntity entity1 = new AiCreditOrderEntity();
        entity1.setLlmOrderId(orderId1);
        entity1.setHoldId(holdId1);

        AiCreditOrderEntity entity2 = new AiCreditOrderEntity();
        entity2.setLlmOrderId(orderId2);
        entity2.setHoldId(holdId2);

        when(aiCreditOrderRepository.findByReservationStatusAndDeliveryStatusAndNextAttemptAtLessThanEqual(
                eq(AiCreditReservationStatus.RESERVED),
                eq(AiCreditDeliveryStatus.NOT_REQUESTED),
                any(LocalDateTime.class)))
                .thenReturn(List.of(entity1, entity2));

        job.retryPendingDeliveries();

        verify(aiCreditOrderService, times(1)).requestCancellation(orderId1, holdId1);
        verify(aiCreditOrderService, times(1)).requestCancellation(orderId2, holdId2);
    }

    @Test
    @DisplayName("resolves purchases whose reservation outcome was unknown")
    void retryPendingDeliveries_shouldResolvePendingReservations() {
        UUID orderId = UUID.randomUUID();
        AiCreditOrderEntity pending = new AiCreditOrderEntity();
        pending.setLlmOrderId(orderId);

        when(aiCreditOrderRepository.findByReservationStatusAndDeliveryStatusAndNextAttemptAtLessThanEqual(
                eq(AiCreditReservationStatus.RESERVED),
                eq(AiCreditDeliveryStatus.NOT_REQUESTED),
                any(LocalDateTime.class)))
                .thenReturn(List.of());
        when(aiCreditOrderRepository.findByReservationStatusAndDeliveryStatusAndNextAttemptAtLessThanEqual(
                eq(AiCreditReservationStatus.PENDING),
                eq(AiCreditDeliveryStatus.NOT_REQUESTED),
                any(LocalDateTime.class)))
                .thenReturn(List.of(pending));

        job.retryPendingDeliveries();

        verify(aiCreditOrderService).requestCancellation(orderId, null);
    }
}
