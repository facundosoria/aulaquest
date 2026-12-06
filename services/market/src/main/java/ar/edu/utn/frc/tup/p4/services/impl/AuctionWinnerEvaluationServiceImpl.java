package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionWinnerEvaluationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Winner evaluation sweep (Task-8418). Selection is not transactional;
 * {@link AuctionWinnerEvaluationWriter} evaluates each auction in its own
 * transaction, so failures never roll back another auction. Metrics are
 * recorded after each transaction ends.
 *
 * <p>Like the closing sweep, batches advance by {@code (closed_at, id)} in
 * bounded passes. A pass fixes its bound at its starting instant. A full
 * batch advances the cursor; a short batch ends the pass. Failed auctions
 * cannot starve later rows; auctions closed during a pass wait for the next.
 * Restarting starts a new pass, safely through idempotent selection.</p>
 *
 * <p>The fixed-delay job guarantees one sweep at a time. Concurrent direct
 * calls are unsupported, though optimistic locking and the idempotent
 * resolver and ledger preserve database correctness.</p>
 */
@Service
public class AuctionWinnerEvaluationServiceImpl implements AuctionWinnerEvaluationService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionWinnerEvaluationServiceImpl.class);

    /** Smallest batch {@link Limit#of(int)} accepts. */
    private static final int MIN_BATCH_SIZE = 1;

    /** Auction persistence, for the awaiting selection. */
    private final AuctionRepository auctions;
    /** Short write transaction of one evaluation. */
    private final AuctionWinnerEvaluationWriter writer;
    /** Evaluation metrics, recorded after each transaction ended. */
    private final AuctionWinnerEvaluationMetrics metrics;
    /** Application time source. */
    private final Clock clock;
    /** Maximum number of auctions evaluated per sweep. */
    private final int batchSize;
    /** Pass in progress after a full batch; null starts a new one. */
    private final AtomicReference<Pass> pass = new AtomicReference<>();

    /**
     * Creates the sweep.
     * @param auctionRepository auction persistence
     * @param evaluationWriter transactional evaluation of one auction
     * @param evaluationMetrics evaluation metrics
     * @param appClock application clock
     * @param configuredBatchSize maximum number of auctions evaluated per sweep
     * @throws IllegalStateException when the batch size is below {@code 1},
     *     which {@link Limit#of(int)} would reject on every tick
     */
    public AuctionWinnerEvaluationServiceImpl(AuctionRepository auctionRepository,
            AuctionWinnerEvaluationWriter evaluationWriter, AuctionWinnerEvaluationMetrics evaluationMetrics,
            Clock appClock, @Value("${market.auctions.winner-evaluation.batch-size:50}") int configuredBatchSize) {
        if (configuredBatchSize < MIN_BATCH_SIZE) {
            throw new IllegalStateException("market.auctions.winner-evaluation.batch-size must be at least 1, got "
                    + configuredBatchSize);
        }
        this.auctions = auctionRepository;
        this.writer = evaluationWriter;
        this.metrics = evaluationMetrics;
        this.clock = appClock;
        this.batchSize = configuredBatchSize;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void evaluateWinners() {
        Pass current = pass.get();
        LocalDateTime bound = current == null ? LocalDateTime.now(clock) : current.bound();
        List<AuctionEntity> batch = current == null
                ? auctions.findAwaitingWinnerEvaluation(bound, Limit.of(batchSize))
                : auctions.findAwaitingWinnerEvaluationAfter(bound, current.afterClosedAt(), current.afterId(),
                        Limit.of(batchSize));
        pass.set(batch.size() < batchSize ? null : Pass.after(bound, batch.get(batch.size() - 1)));
        for (AuctionEntity awaiting : batch) {
            try {
                evaluate(awaiting);
            } catch (RuntimeException ex) {
                metrics.recordFailure();
                LOGGER.warn("Auction {} winner could not be evaluated, retried on a later pass: {}",
                        awaiting.getId(), ex.getMessage(), ex);
            }
        }
    }

    /**
     * One bounded traversal of the auctions awaiting their evaluation.
     * @param bound instant the pass started; later closings wait for the next
     *     pass
     * @param afterClosedAt closing moment of the last row of the previous full
     *     batch
     * @param afterId identity of the last row of the previous full batch
     */
    private record Pass(LocalDateTime bound, LocalDateTime afterClosedAt, UUID afterId) {

        /**
         * Continues a pass after the last auction of a full batch.
         * @param bound instant the pass started
         * @param last last auction of the full batch
         * @return the pass positioned after that auction
         */
        static Pass after(LocalDateTime bound, AuctionEntity last) {
            return new Pass(bound, last.getClosedAt(), last.getId());
        }
    }

    /**
     * Evaluates one auction. A run that loses the optimistic lock to a
     * concurrent evaluation or cancellation leaves it as that one left it.
     * @param awaiting auction read by the sweep, detached
     */
    private void evaluate(AuctionEntity awaiting) {
        try {
            AuctionWinnerEvaluationWriter.Outcome outcome = writer.evaluate(awaiting.getOrganizationId(),
                    awaiting.getId(), awaiting.getVersion());
            metrics.record(outcome);
            switch (outcome) {
                case EVALUATED -> LOGGER.info("Auction {} winner evaluated, settlement registered",
                        awaiting.getId());
                case TIE_DRAWN -> LOGGER.info("Auction {} winner drawn among tied bids, settlement registered",
                        awaiting.getId());
                case NO_CONFIRMED_BIDS -> LOGGER.debug("Auction {} has no confirmed bids to evaluate; skipped",
                        awaiting.getId());
                default -> LOGGER.info("Auction {} is not awaiting its winner evaluation as read; skipped",
                        awaiting.getId());
            }
        } catch (OptimisticLockingFailureException concurrent) {
            metrics.recordConflict();
            LOGGER.info("Auction {} was evaluated or cancelled by a concurrent run; skipped", awaiting.getId());
        }
    }
}
