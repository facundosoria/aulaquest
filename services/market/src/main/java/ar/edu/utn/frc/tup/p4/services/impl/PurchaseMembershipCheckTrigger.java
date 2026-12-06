package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.PurchaseMembershipCheckService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Submits off-thread membership checks to {@code purchaseMembershipCheckExecutor}
 * after the calling transaction commits (Task #14242, GitHub #358 point 3.3).
 */
@Component
public class PurchaseMembershipCheckTrigger {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(PurchaseMembershipCheckTrigger.class);

    /**
     * Service performing the membership revalidation and confirmation decision.
     */
    private final PurchaseMembershipCheckService checkService;

    /**
     * Dedicated executor pool for off-thread membership checks.
     */
    private final TaskExecutor taskExecutor;

    /**
     * Builds the trigger with its check service and dedicated executor.
     *
     * @param service service performing the membership check
     * @param executor executor where checks are submitted
     */
    public PurchaseMembershipCheckTrigger(
            PurchaseMembershipCheckService service,
            @Qualifier("purchaseMembershipCheckExecutor") TaskExecutor executor) {
        this.checkService = service;
        this.taskExecutor = executor;
    }

    /**
     * Schedules an off-thread membership check to run after the active
     * transaction commits, or submits immediately when no transaction
     * synchronization is active.
     *
     * @param orderId persisted order identifier
     */
    public void requestAfterCommit(Long orderId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submit(orderId);
                }
            });
            return;
        }
        submit(orderId);
    }

    /**
     * Submits the check task to the executor. Rejections are logged at
     * {@code WARN} because the periodic job will retry pending orders.
     *
     * @param orderId persisted order identifier
     */
    private void submit(Long orderId) {
        try {
            taskExecutor.execute(() -> runSafely(orderId));
        } catch (TaskRejectedException ex) {
            LOGGER.warn("Membership check submission rejected, job will retry for orderId={}: {}",
                    orderId, ex.getMessage());
        }
    }

    /**
     * Executes the check and swallows any {@link RuntimeException} with a
     * {@code WARN} log. Never runs the check on the caller thread.
     *
     * @param orderId persisted order identifier
     */
    private void runSafely(Long orderId) {
        try {
            checkService.checkAndConfirm(orderId);
        } catch (RuntimeException ex) {
            LOGGER.warn("Membership check execution failed for orderId={}: {}",
                    orderId, ex.getMessage(), ex);
        }
    }
}
