package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementRetryService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementRetryMetrics.ClosureOutcome;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionSettlementRetryMetrics.RetryOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Retry sweep of the winner steps and closing sweep (US #8397, Task #8419).
 * Selection is not transactional; {@link AuctionSettlementRetryWriter} retries
 * each step in a transaction of its own and {@link AuctionSettlementCloser}
 * closes each auction in another, so a failure or a lost race on one never
 * rolls back the command of another.
 *
 * <p>A sweep visits every step due at its starting instant exactly once: it
 * reads full batches by {@code (next_attempt_at, id)} keyset until a short one,
 * so a step whose retry keeps failing unexpectedly cannot starve the ones
 * behind it, and a step that becomes due meanwhile waits for the next sweep.
 * Nothing is kept between step sweeps.</p>
 *
 * <p>The closing sweep reads one batch per tick and continues past the last
 * auction it visited by keyset, so unresolved auctions cannot starve the ones
 * behind them; a short or empty batch ends the pass and the next tick starts
 * a new one from the beginning.</p>
 */
@Service
public class AuctionSettlementRetryServiceImpl implements AuctionSettlementRetryService {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionSettlementRetryServiceImpl.class);

    /** Smallest batch {@link Limit#of(int)} accepts. */
    private static final int MIN_BATCH_SIZE = 1;

    /** Winner steps that are retried here. */
    private static final List<AuctionSettlementStepType> WINNER_STEPS =
            List.of(AuctionSettlementStepType.LEDGER_CONFIRM, AuctionSettlementStepType.ITEM_CREDIT);

    /** Statuses a winner step can be retried from. */
    private static final List<AuctionSettlementStepStatus> RETRYABLE =
            List.of(AuctionSettlementStepStatus.PENDING, AuctionSettlementStepStatus.IN_FLIGHT, AuctionSettlementStepStatus.FAILED);

    /** Settlement step persistence, for the due selection. */
    private final AuctionSettlementStepRepository steps;

    /** Auction persistence, for the closing selection. */
    private final AuctionRepository auctions;

    /** Short write transaction of one retry. */
    private final AuctionSettlementRetryWriter writer;

    /** Short write transaction of one closing. */
    private final AuctionSettlementCloser closer;

    /** Retry metrics, recorded after each transaction ended. */
    private final AuctionSettlementRetryMetrics metrics;

    /** Application time source. */
    private final Clock clock;

    /** Maximum number of steps or auctions read per batch. */
    private final int batchSize;

    /** Reserves AI credits for the winner before a charge retry transaction. */
    private final AuctionAiCreditsReservation aiCreditsReservation;

    /** Last auction visited by the closing pass, {@code null} between passes. */
    private final AtomicReference<UUID> closingCursor = new AtomicReference<>();

    /**
     * Creates the sweep.
     * @param stepRepository settlement step persistence
     * @param auctionRepository auction persistence
     * @param retryWriter transactional retry of one step
     * @param settlementCloser transactional closing of one auction
     * @param retryMetrics retry metrics
     * @param appClock application clock
     * @param configuredBatchSize maximum number of rows per batch
     * @param aiCredits reserves AI credits for the winner before a charge retry
     * @throws IllegalStateException when the batch size is below {@code 1},
     *     which {@link Limit#of(int)} would reject on every tick
     */
    public AuctionSettlementRetryServiceImpl(AuctionSettlementStepRepository stepRepository,
            AuctionRepository auctionRepository, AuctionSettlementRetryWriter retryWriter,
            AuctionSettlementCloser settlementCloser, AuctionSettlementRetryMetrics retryMetrics, Clock appClock,
            @Value("${market.auctions.settlement.batch-size:50}") int configuredBatchSize,
            AuctionAiCreditsReservation aiCredits) {
        if (configuredBatchSize < MIN_BATCH_SIZE) {
            throw new IllegalStateException("market.auctions.settlement.batch-size must be at least 1, got "
                    + configuredBatchSize);
        }
        this.steps = stepRepository;
        this.auctions = auctionRepository;
        this.writer = retryWriter;
        this.closer = settlementCloser;
        this.metrics = retryMetrics;
        this.clock = appClock;
        this.batchSize = configuredBatchSize;
        this.aiCreditsReservation = aiCredits;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void retryDueSteps() {
        LocalDateTime bound = LocalDateTime.now(clock);
        for (AuctionSettlementStepType type : WINNER_STEPS) {
            Set<AuctionSettlementStepType> types = EnumSet.of(type);
            List<AuctionSettlementStepEntity> batch = steps.findDueByStatuses(types, RETRYABLE, bound,
                    Limit.of(batchSize));
            while (!batch.isEmpty()) {
                batch.forEach(this::retry);
                AuctionSettlementStepEntity last = batch.get(batch.size() - 1);
                batch = batch.size() < batchSize ? List.of()
                        : steps.findDueAfterByStatuses(types, RETRYABLE, bound, last.getNextAttemptAt(),
                                last.getId(), Limit.of(batchSize));
            }
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void closeSettledAuctions() {
        UUID after = closingCursor.get();
        List<UUID> releasing = after == null
                ? auctions.findIdsByStatus(AuctionStatus.RELEASING_LOSERS, Limit.of(batchSize))
                : auctions.findIdsByStatusAfter(AuctionStatus.RELEASING_LOSERS, after, Limit.of(batchSize));
        closingCursor.set(releasing.size() < batchSize ? null : releasing.get(releasing.size() - 1));
        for (UUID auctionId : releasing) {
            try {
                ClosureOutcome outcome = closer.closeIfSettled(auctionId);
                if (outcome != ClosureOutcome.NOT_READY) {
                    LOGGER.info("Auction {} closed by the sweep: {}", auctionId, outcome);
                }
            } catch (OptimisticLockingFailureException concurrent) {
                metrics.recordClosure(ClosureOutcome.CONFLICT);
            } catch (RuntimeException ex) {
                metrics.recordClosure(ClosureOutcome.FAILED);
                LOGGER.warn("Auction {} could not be closed, retried on a later sweep: {}", auctionId,
                        ex.getMessage(), ex);
            }
        }
    }

    /**
     * Retries one step and counts what happened; no failure escapes.
     * @param step due step read by the sweep, detached
     */
    private void retry(AuctionSettlementStepEntity step) {
        try {
            if (step.getStepType() == AuctionSettlementStepType.LEDGER_CONFIRM
                    && aiCreditsReservation.mustWait(step.getOrganizationId(), step.getAuctionId())) {
                return;
            }
            RetryOutcome outcome = writer.retry(step.getOrganizationId(), step.getId());
            metrics.recordRetry(step.getStepType(), outcome);
            switch (outcome) {
                case RETRIED -> LOGGER.info("Settlement step {} sent again", step.getId());
                case EXHAUSTED, NOT_DELIVERABLE, HOLD_UNAVAILABLE -> LOGGER.warn(
                        "Settlement step {} failed for good, auction failed: {}", step.getId(), outcome);
                default -> LOGGER.debug("Settlement step {} is no longer a due retry; skipped", step.getId());
            }
        } catch (OptimisticLockingFailureException concurrent) {
            metrics.recordRetry(step.getStepType(), RetryOutcome.CONFLICT);
            LOGGER.info("Settlement step {} was changed by a concurrent run; skipped", step.getId());
        } catch (RuntimeException ex) {
            metrics.recordRetry(step.getStepType(), RetryOutcome.FAILED);
            LOGGER.warn("Settlement step {} could not be retried, tried on a later sweep: {}", step.getId(),
                    ex.getMessage(), ex);
        }
    }
}
