package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionWinnerSettlementService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionWinnerSettlementMetrics.StartOutcome;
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
 * Winner settlement sweep (US #8397, Task #8418). Selection is not
 * transactional; {@link AuctionWinnerSettlementWriter} starts each auction in
 * a transaction of its own, so a failure or a lost race on one auction never
 * rolls back the command of another. Each outcome is counted in
 * {@link AuctionWinnerSettlementMetrics} once its transaction has ended.
 *
 * <p>Like the closing and the evaluation sweeps, batches advance by
 * {@code (closed_at, id)} in bounded passes. A pass fixes its bound at its
 * starting instant; a full batch advances the cursor and a short one ends the
 * pass, so an auction whose start keeps failing cannot starve the rows behind
 * it, and auctions evaluated during a pass wait for the next one. The pass
 * lives in memory; a restart starts a new one.</p>
 */
@Service
public class AuctionWinnerSettlementServiceImpl implements AuctionWinnerSettlementService {

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionWinnerSettlementServiceImpl.class);

    /** Smallest batch {@link Limit#of(int)} accepts. */
    private static final int MIN_BATCH_SIZE = 1;

    /** Auction persistence, for the awaiting selection. */
    private final AuctionRepository auctions;
    /** Short write transaction of one settlement start. */
    private final AuctionWinnerSettlementWriter writer;
    /** Settlement metrics, recorded after each transaction ended. */
    private final AuctionWinnerSettlementMetrics metrics;
    /** Application time source. */
    private final Clock clock;
    /** Maximum number of auctions started per sweep. */
    private final int batchSize;
    /** Reserves AI credits for the winner before the start transaction. */
    private final AuctionAiCreditsReservation aiCreditsReservation;
    /** Pass in progress after a full batch; null starts a new one. */
    private final AtomicReference<Pass> pass = new AtomicReference<>();

    /**
     * Creates the sweep.
     * @param auctionRepository auction persistence
     * @param settlementWriter transactional start of one settlement
     * @param settlementMetrics settlement metrics
     * @param appClock application clock
     * @param configuredBatchSize maximum number of auctions started per sweep
     * @param aiCredits reserves AI credits for the winner before the start transaction
     * @throws IllegalStateException when the batch size is below {@code 1},
     *     which {@link Limit#of(int)} would reject on every tick
     */
    public AuctionWinnerSettlementServiceImpl(AuctionRepository auctionRepository,
            AuctionWinnerSettlementWriter settlementWriter, AuctionWinnerSettlementMetrics settlementMetrics,
            Clock appClock, @Value("${market.auctions.settlement.batch-size:50}") int configuredBatchSize,
            AuctionAiCreditsReservation aiCredits) {
        if (configuredBatchSize < MIN_BATCH_SIZE) {
            throw new IllegalStateException("market.auctions.settlement.batch-size must be at least 1, got "
                    + configuredBatchSize);
        }
        this.auctions = auctionRepository;
        this.writer = settlementWriter;
        this.metrics = settlementMetrics;
        this.clock = appClock;
        this.batchSize = configuredBatchSize;
        this.aiCreditsReservation = aiCredits;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void startSettlements() {
        Pass current = pass.get();
        LocalDateTime bound = current == null ? LocalDateTime.now(clock) : current.bound();
        List<AuctionEntity> batch = current == null
                ? auctions.findAwaitingSettlementStart(bound, Limit.of(batchSize))
                : auctions.findAwaitingSettlementStartAfter(bound, current.afterClosedAt(), current.afterId(),
                        Limit.of(batchSize));
        pass.set(batch.size() < batchSize ? null : Pass.after(bound, batch.get(batch.size() - 1)));
        for (AuctionEntity awaiting : batch) {
            start(awaiting);
        }
    }

    /**
     * One bounded traversal of the auctions awaiting their settlement start.
     * @param bound instant the pass started; later evaluations wait for the next pass
     * @param afterClosedAt closing moment of the last row of the previous full batch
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
     * Starts one settlement and counts what happened; no failure escapes.
     * @param awaiting auction read by the sweep, detached
     */
    private void start(AuctionEntity awaiting) {
        try {
            if (aiCreditsReservation.mustWait(awaiting.getOrganizationId(), awaiting.getId())) {
                return;
            }
            StartOutcome outcome = writer.start(awaiting.getOrganizationId(), awaiting.getId(), awaiting.getVersion());
            metrics.recordStart(outcome);
            switch (outcome) {
                case STARTED -> LOGGER.info("Auction {} settlement started, winner charge requested",
                        awaiting.getId());
                case WINNER_HOLD_UNAVAILABLE -> LOGGER.warn(
                        "Auction {} winner hold is gone, settlement failed with nothing charged", awaiting.getId());
                default -> LOGGER.info("Auction {} is not a settlement to start as read; skipped",
                        awaiting.getId());
            }
        } catch (OptimisticLockingFailureException concurrent) {
            metrics.recordStart(StartOutcome.CONFLICT);
            LOGGER.info("Auction {} was changed by a concurrent run; skipped", awaiting.getId());
        } catch (RuntimeException ex) {
            metrics.recordStart(StartOutcome.FAILED);
            LOGGER.warn("Auction {} settlement could not be started, retried on a later pass: {}",
                    awaiting.getId(), ex.getMessage(), ex);
        }
    }
}
