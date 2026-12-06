package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.services.impl.OrderProvisionTrigger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class OrderProvisionTriggerTest {

    private final OrderItemProvisionService provisionService = mock(OrderItemProvisionService.class);

    @Test
    @DisplayName("runs the provisioning hop on the executor")
    void requestProvision_shouldRunTheHopOnTheExecutor() {
        new OrderProvisionTrigger(provisionService, new SyncTaskExecutor()).requestProvision(7L);

        verify(provisionService).requestProvision(7L);
    }

    @Test
    @DisplayName("a rejected submission is logged, not thrown to the purchase request")
    void requestProvision_shouldSwallowARejectedSubmission() {
        TaskExecutor rejecting = task -> {
            throw new TaskRejectedException("queue full");
        };

        assertThatCode(() -> new OrderProvisionTrigger(provisionService, rejecting).requestProvision(7L))
                .doesNotThrowAnyException();
        verify(provisionService, never()).requestProvision(anyLong());
    }

    @Test
    @DisplayName("a failing hop is logged, not propagated from the worker")
    void requestProvision_shouldSwallowAFailingHop() {
        doThrow(new IllegalStateException("boom")).when(provisionService).requestProvision(7L);

        assertThatCode(() -> new OrderProvisionTrigger(provisionService, new SyncTaskExecutor()).requestProvision(7L))
                .doesNotThrowAnyException();
    }
}
