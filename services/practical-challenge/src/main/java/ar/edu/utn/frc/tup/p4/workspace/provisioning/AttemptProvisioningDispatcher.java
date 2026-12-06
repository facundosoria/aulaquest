package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * Hands attempts to the bounded provisioning executor. The row in PROVISIONING
 * is the durable intent, so a hand-over is only a hint to start sooner: a
 * rejected or lost hand-over costs the sweeper interval, never the provisioning.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class AttemptProvisioningDispatcher {

    /** Dispatcher logger. */
    private static final Logger LOG = LoggerFactory.getLogger(AttemptProvisioningDispatcher.class);

    /** Runs the work. */
    private final AttemptProvisioningJob job;

    /** Bounded executor of the jobs. */
    private final Executor executor;

    /** Ids handed to the executor whose run has not finished, so a re-submission does not queue them twice. */
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

    /**
     * Creates the dispatcher.
     * @param provisioningJob the work to run
     * @param provisioningExecutor the bounded executor, which propagates the logging context
     */
    public AttemptProvisioningDispatcher(AttemptProvisioningJob provisioningJob,
            @Qualifier(AttemptProvisioningConfiguration.EXECUTOR) Executor provisioningExecutor) {
        this.job = provisioningJob;
        this.executor = provisioningExecutor;
    }

    /**
     * Starts the job once the transaction that queued the row has committed, so
     * the job can never look for a row that is not visible yet. Without a
     * transaction the row is already committed and the job starts right away.
     * @param attemptId the attempt whose row was just queued
     */
    public void submitAfterCommit(String attemptId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            submit(attemptId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                submit(attemptId);
            }
        });
    }

    /**
     * Runs the job on the executor.
     * @param attemptId the attempt to provision
     * @return {@code true} when the executor accepted it or already holds it queued or running,
     *         {@code false} when its queue is full
     */
    public boolean submit(String attemptId) {
        if (!inFlight.add(attemptId)) {
            return true;
        }
        try {
            executor.execute(() -> {
                try {
                    job.run(attemptId);
                } finally {
                    inFlight.remove(attemptId);
                }
            });
            return true;
        } catch (RejectedExecutionException saturated) {
            inFlight.remove(attemptId);
            LOG.warn("The attempt provisioning executor is saturated; attempt {} waits for the sweeper",
                    attemptId);
            return false;
        }
    }
}
