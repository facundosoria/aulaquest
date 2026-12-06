package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionHoldReleaseObservationEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionSettlementStepEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionSettlementStepType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionSettlementStepRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionLoserReleaseService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLoserReleaseMetrics.DispatchOutcome;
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
 * Loser release and charge sweep (US #8397, Task #8419; DEC-048). It is not
 * transactional on purpose: one batch of due steps is read in the
 * repository's own short transaction and {@link AuctionLoserReleaseWriter}
 * dispatches each one in a transaction of its own, so a failure or a lost
 * race on one step never rolls back the command of another. Outcomes are
 * counted in {@link AuctionLoserReleaseMetrics} after each transaction.
 *
 * <p>The sweep is global: it reads due steps of every organization and each
 * step carries its own organization, which the writer uses for every read and
 * write of that release. It never chooses an organization.</p>
 *
 * <p>Batches advance fairly in bounded passes. A pass starts from the
 * longest overdue step and captures the clock at its start as its bound; after
 * a full batch the next tick continues past its last
 * {@code (next_attempt_at, id)} by keyset, and a short batch ends the pass so
 * the next tick starts a new one. A step whose dispatch keeps failing
 * unexpectedly therefore cannot starve the steps behind it: it is retried
 * when the next pass reaches it, and steps that become due during a pass wait
 * for the next pass. The pass lives in memory; a restart starts a new one.</p>
 */
@Service
public class AuctionLoserReleaseServiceImpl implements AuctionLoserReleaseService {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionLoserReleaseServiceImpl.class);

    /** Smallest batch {@link Limit#of(int)} accepts. */
    private static final int MIN_BATCH_SIZE = 1;

    /** Statuses a release can be sent from. */
    private static final List<AuctionSettlementStepStatus> SENDABLE =
            List.of(AuctionSettlementStepStatus.PENDING, AuctionSettlementStepStatus.IN_FLIGHT,
                    AuctionSettlementStepStatus.FAILED);

    /** Settlement step persistence, for the due selection. */
    private final AuctionSettlementStepRepository steps;

    /** Short write transaction of one release. */
    private final AuctionLoserReleaseWriter writer;

    /** Dispatch metrics, recorded after each transaction ended. */
    private final AuctionLoserReleaseMetrics metrics;

    /** Application time source. */
    private final Clock clock;

    /** Maximum number of releases dispatched per sweep. */
    private final int batchSize;

    /** Pass in progress after a full batch; null starts a new one. */
    private final AtomicReference<Pass> pass = new AtomicReference<>();

    /**
     * Creates the sweep.
     * @param stepRepository settlement step persistence
     * @param releaseWriter transactional dispatch of one release
     * @param releaseMetrics loser release metrics
     * @param appClock application clock
     * @param configuredBatchSize maximum number of releases dispatched per sweep
     * @throws IllegalStateException when the batch size is below {@code 1},
     *     which {@link Limit#of(int)} would reject on every tick
     */
    public AuctionLoserReleaseServiceImpl(AuctionSettlementStepRepository stepRepository,
            AuctionLoserReleaseWriter releaseWriter, AuctionLoserReleaseMetrics releaseMetrics, Clock appClock,
            @Value("${market.auctions.loser-release.batch-size:50}") int configuredBatchSize) {
        if (configuredBatchSize < MIN_BATCH_SIZE) {
            throw new IllegalStateException("market.auctions.loser-release.batch-size must be at least 1, got "
                    + configuredBatchSize);
        }
        this.steps = stepRepository;
        this.writer = releaseWriter;
        this.metrics = releaseMetrics;
        this.clock = appClock;
        this.batchSize = configuredBatchSize;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void dispatchDueReleases() {
        confirmExpiredFailures();
        Pass current = pass.get();
        LocalDateTime bound = current == null ? LocalDateTime.now(clock) : current.bound();
        List<AuctionSettlementStepEntity> due = current == null
                ? steps.findDueByStatuses(AuctionSettlementStepType.perLosingBid(), SENDABLE, bound,
                        Limit.of(batchSize))
                : steps.findDueAfterByStatuses(AuctionSettlementStepType.perLosingBid(), SENDABLE, bound,
                        current.afterNextAttemptAt(), current.afterId(), Limit.of(batchSize));
        pass.set(due.size() < batchSize ? null : Pass.after(bound, due.get(due.size() - 1)));
        for (AuctionSettlementStepEntity step : due) {
            dispatch(step.getOrganizationId(), step.getId());
        }
    }

    /**
     * Confirms the steps left failed as {@code BID_ALREADY_RELEASED} whose
     * hold has an expiry observation: for a loser an expiry is a release, so
     * they must not stay in error. Nothing is sent; no failure escapes.
     */
    private void confirmExpiredFailures() {
        List<AuctionSettlementStepEntity> failed = steps.findFailedByExpiredHold(
                AuctionSettlementStepType.LOSER_RELEASE, AuctionSettlementStepStatus.FAILED,
                AuctionLoserReleaseWriter.ALREADY_RELEASED_ERROR,
                AuctionHoldReleaseObservationEntity.EXPIRED_REASON, Limit.of(batchSize));
        for (AuctionSettlementStepEntity step : failed) {
            try {
                DispatchOutcome outcome = writer.confirmExpired(step.getOrganizationId(), step.getId());
                metrics.recordDispatch(outcome);
                LOGGER.info("Loser release {} failed by an expiry reconciled: {}", step.getId(), outcome);
            } catch (OptimisticLockingFailureException concurrent) {
                metrics.recordDispatch(DispatchOutcome.CONFLICT);
            } catch (RuntimeException ex) {
                metrics.recordDispatch(DispatchOutcome.FAILED);
                LOGGER.warn("Loser release {} could not be reconciled with its expiry: {}",
                        step.getId(), ex.getMessage(), ex);
            }
        }
    }

    /**
     * One bounded traversal of the due releases.
     * @param bound instant the pass started; steps due later wait for the next pass
     * @param afterNextAttemptAt next attempt of the last row of the previous batch
     * @param afterId identity of the last row of the previous batch
     */
    private record Pass(LocalDateTime bound, LocalDateTime afterNextAttemptAt, Long afterId) {

        /**
         * Continues a pass after the last step of a full batch.
         * @param bound instant the pass started
         * @param last last step of the full batch
         * @return the pass positioned after that step
         */
        static Pass after(LocalDateTime bound, AuctionSettlementStepEntity last) {
            return new Pass(bound, last.getNextAttemptAt(), last.getId());
        }
    }

    /**
     * Dispatches one release and counts what happened; no failure escapes.
     * @param organizationId organization the due step belongs to, carried by the row
     *     the sweep read
     * @param stepId due step read by the sweep
     */
    private void dispatch(UUID organizationId, Long stepId) {
        try {
            DispatchOutcome outcome = writer.dispatch(organizationId, stepId);
            metrics.recordDispatch(outcome);
            switch (outcome) {
                case DISPATCHED -> LOGGER.info("Loser release {} dispatched", stepId);
                case RETRIED -> LOGGER.info("Loser release {} sent again", stepId);
                case EXHAUSTED -> LOGGER.warn("Loser release {} attempts spent, left failed for the administrator",
                        stepId);
                case NO_HOLD, ALREADY_RELEASED, CANCELLED -> LOGGER.warn(
                        "Loser release {} not sent, step marked failed: {}", stepId, outcome);
                case RELEASED_BY_ACCOUNTING -> LOGGER.info(
                        "Loser release {} confirmed from an Accounting release", stepId);
                case NOT_RELEASING -> LOGGER.debug(
                        "Loser release {} waits: its auction is not releasing losers", stepId);
                default -> LOGGER.info("Loser release {} is no longer a due release; skipped", stepId);
            }
        } catch (OptimisticLockingFailureException concurrent) {
            metrics.recordDispatch(DispatchOutcome.CONFLICT);
            LOGGER.info("Loser release {} was changed by a concurrent answer; skipped", stepId);
        } catch (RuntimeException ex) {
            metrics.recordDispatch(DispatchOutcome.FAILED);
            LOGGER.warn("Loser release {} could not be dispatched, retried on a later tick: {}",
                    stepId, ex.getMessage(), ex);
        }
    }
}
