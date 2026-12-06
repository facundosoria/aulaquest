package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.repositories.AuctionRepository;
import ar.edu.utn.frc.tup.p4.services.AuctionClosureService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Closing sweep of expired auctions (Task-8417). It is not transactional on
 * purpose: one batch of expired open auctions is read in the repository's own
 * short transaction, and {@link AuctionClosureWriter} then closes each one in
 * a short transaction of its own, so a failure or a lost race on one auction
 * never rolls back another. Each processed auction is counted in
 * {@link AuctionClosureMetrics} once its transaction has ended.
 *
 * <p>Batches advance fairly in bounded passes. A pass starts from the oldest
 * expired auction and fixes its bound at the instant it started: only
 * auctions with {@code ends_at} up to that bound belong to it. After a full
 * batch the next tick continues past its last {@code (ends_at, id)} by keyset;
 * a short batch ends the pass and the next tick starts a new one. Auctions
 * whose closing keeps failing therefore cannot starve the ones behind them,
 * and auctions expiring during a pass, however many, wait for the next pass,
 * so earlier failures are retried after a bounded number of ticks.</p>
 *
 * <p>The pass lives in memory: a restart starts a new pass, which is harmless
 * because the selection is idempotent. It assumes one sweep at a time, as the
 * fixed-delay job guarantees; concurrent direct calls are not a supported
 * usage, though the database stays correct through optimistic locking.</p>
 */
@Service
public class AuctionClosureServiceImpl implements AuctionClosureService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(AuctionClosureServiceImpl.class);

    /** Smallest batch {@link Limit#of(int)} accepts. */
    private static final int MIN_BATCH_SIZE = 1;

    /** Auction persistence, for the expired selection. */
    private final AuctionRepository auctions;
    /** Short write transaction of one closing. */
    private final AuctionClosureWriter writer;
    /** Closing metrics, recorded after each transaction ended. */
    private final AuctionClosureMetrics metrics;
    /** Application time source. */
    private final Clock clock;
    /** Maximum number of auctions closed per sweep. */
    private final int batchSize;
    /** Pass in progress after a full batch; null starts a new one. */
    private final AtomicReference<Pass> pass = new AtomicReference<>();

    /**
     * Creates the sweep.
     * @param auctionRepository auction persistence
     * @param closureWriter transactional closing of one auction
     * @param closureMetrics closing metrics
     * @param appClock application clock
     * @param configuredBatchSize maximum number of auctions closed per sweep
     * @throws IllegalStateException when the batch size is below {@code 1},
     *     which {@link Limit#of(int)} would reject on every tick
     */
    public AuctionClosureServiceImpl(AuctionRepository auctionRepository, AuctionClosureWriter closureWriter,
                                     AuctionClosureMetrics closureMetrics, Clock appClock,
                                     @Value("${market.auctions.closure.batch-size:50}") int configuredBatchSize) {
        if (configuredBatchSize < MIN_BATCH_SIZE) {
            throw new IllegalStateException("market.auctions.closure.batch-size must be at least 1, got "
                    + configuredBatchSize);
        }
        this.auctions = auctionRepository;
        this.writer = closureWriter;
        this.metrics = closureMetrics;
        this.clock = appClock;
        this.batchSize = configuredBatchSize;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void closeExpiredAuctions() {
        Pass current = pass.get();
        LocalDateTime bound = current == null ? LocalDateTime.now(clock) : current.bound();
        List<AuctionEntity> batch = current == null
                ? auctions.findExpiredOpen(bound, Limit.of(batchSize))
                : auctions.findExpiredOpenAfter(bound, current.afterEndsAt(), current.afterId(), Limit.of(batchSize));
        pass.set(batch.size() < batchSize ? null : Pass.after(bound, batch.get(batch.size() - 1)));
        for (AuctionEntity expired : batch) {
            try {
                close(expired);
            } catch (RuntimeException ex) {
                metrics.recordFailure();
                AuctionSettlementLog.auction(LOGGER, Level.WARN, "settlement.auction.close_failed", expired.getId(),
                        ex.getClass().getSimpleName(), overdueMillis(expired));
                LOGGER.debug("Auction {} closing failure, retried on a later tick", expired.getId(), ex);
            }
        }
    }

    /**
     * One bounded traversal of the expired auctions.
     * @param bound instant the pass started; later expirations wait for the next pass
     * @param afterEndsAt closing time of the last row of the previous full batch
     * @param afterId identity of the last row of the previous full batch
     */
    private record Pass(LocalDateTime bound, LocalDateTime afterEndsAt, UUID afterId) {

        /**
         * Continues a pass after the last auction of a full batch.
         * @param bound instant the pass started
         * @param last last auction of the full batch
         * @return the pass positioned after that auction
         */
        static Pass after(LocalDateTime bound, AuctionEntity last) {
            return new Pass(bound, last.getEndsAt(), last.getId());
        }
    }

    private long overdueMillis(AuctionEntity expired) {
        return Math.max(0, Duration.between(expired.getEndsAt(), LocalDateTime.now(clock)).toMillis());
    }

    /**
     * Closes one expired auction. A run that loses the optimistic lock to a
     * concurrent closing or cancellation leaves it as that one left it.
     * @param expired auction read by the sweep, detached
     */
    private void close(AuctionEntity expired) {
        try {
            AuctionClosureWriter.Closure closure = writer.close(expired.getId(), expired.getVersion());
            metrics.recordClosure(closure);
            switch (closure.outcome()) {
                case DESERTED, EVALUATING_WINNER -> AuctionSettlementLog.auction(LOGGER, Level.INFO,
                        "settlement.auction.closed", expired.getId(), closure.outcome().name(),
                        closure.lag().toMillis());
                default -> LOGGER.info("Auction {} is no longer expired and open as read; skipped",
                        expired.getId());
            }
        } catch (OptimisticLockingFailureException concurrent) {
            metrics.recordConflict();
            LOGGER.info("Auction {} was closed or cancelled by a concurrent run; skipped", expired.getId());
        }
    }
}
