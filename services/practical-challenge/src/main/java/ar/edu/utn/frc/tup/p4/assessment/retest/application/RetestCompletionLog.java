package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeCompletionListener;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestRepository;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Writes the end of a retest run to the log, with the batch, the item, the attempt and the organization, so a
 * batch is followed with a {@code grep} of its identifier once the result notice closed the re-correction. A run
 * that is not a retest is ignored.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class RetestCompletionLog implements RegradeCompletionListener {

    /** Persistence of the batches and their items. */
    private final RetestRepository retests;

    /**
     * Creates the listener.
     * @param retestRepository persistence of the batches and their items
     */
    public RetestCompletionLog(RetestRepository retestRepository) {
        this.retests = retestRepository;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void completed(UUID regradeId) {
        retests.findItemByRegrade(regradeId).ifPresent(item -> log.info(
                "Retest regrade {} finished: item {} of batch {} for attempt {} (organization {})",
                regradeId, item.itemId(), item.batchId(), item.attemptId(), item.organizationId()));
    }
}
