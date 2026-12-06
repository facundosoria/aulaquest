package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.OrderProvisionExecutorConfig;
import ar.edu.utn.frc.tup.p4.services.OrderItemProvisionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Component;

/**
 * Runs the provisioning hop of a synchronously granted hold on
 * {@link OrderProvisionExecutorConfig#ORDER_PROVISION_EXECUTOR} instead of the
 * purchase request thread.
 *
 * <p>The hand-off is not durable: if the task is rejected or the process stops
 * before it runs, the order stays in {@code HOLD_GRANTED} and the hold TTL
 * reconciliation ({@code BankHoldReconciliationJob}) expires it, releasing the
 * coins.</p>
 */
@Component
public class OrderProvisionTrigger {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(OrderProvisionTrigger.class);

    /**
     * Service running the provisioning hop.
     */
    private final OrderItemProvisionService provisionService;

    /**
     * Executor the hop runs on.
     */
    private final TaskExecutor taskExecutor;

    /**
     * Builds the trigger.
     *
     * @param service service running the provisioning hop
     * @param executor executor the hop runs on
     */
    public OrderProvisionTrigger(
            OrderItemProvisionService service,
            @Qualifier(OrderProvisionExecutorConfig.ORDER_PROVISION_EXECUTOR) TaskExecutor executor) {
        this.provisionService = service;
        this.taskExecutor = executor;
    }

    /**
     * Submits the provisioning hop of the order.
     *
     * @param orderId order whose hold was granted
     */
    public void requestProvision(Long orderId) {
        try {
            taskExecutor.execute(() -> runSafely(orderId));
        } catch (TaskRejectedException ex) {
            LOGGER.warn("Provision submission rejected for orderId={}; the order stays HOLD_GRANTED until "
                    + "the hold TTL reconciliation expires it: {}", orderId, ex.getMessage());
        }
    }

    /**
     * Runs the hop, logging instead of propagating failures.
     *
     * @param orderId order whose hold was granted
     */
    private void runSafely(Long orderId) {
        try {
            provisionService.requestProvision(orderId);
        } catch (RuntimeException ex) {
            LOGGER.warn("Provision failed for orderId={}: {}", orderId, ex.getMessage(), ex);
        }
    }
}
