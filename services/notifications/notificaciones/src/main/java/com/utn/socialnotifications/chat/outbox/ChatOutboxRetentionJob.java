package com.utn.socialnotifications.chat.outbox;

import com.utn.socialnotifications.chat.model.ChatOutboxStatus;
import com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Removes chat outbox rows that have outlived their purpose and reports the backlog that is filling.
 *
 * <p>It is deliberately not gated by the {@code kafka} profile. The relay only exists when the
 * profile is on, but the writer keeps appending rows either way, so the job that decides when a row
 * may disappear must run in the default profile too. Published rows are pruned by the age of their
 * publication; failed rows by the age of their last attempt, read from {@code next_attempt_at}
 * because the table carries no failure timestamp and every row has that instant set (the constructor
 * always writes it and {@code recordFailure} keeps it on the exhausted attempt that marks the row
 * {@code FAILED}). Pending rows are never deleted: they are the ones still owed to Kafka.</p>
 *
 * <p>Deletion happens in bounded chunks found by id and then deleted, so no single statement grows
 * with the backlog and the same query runs on H2 and PostgreSQL. The whole run shares one
 * transaction, and the pre-computed cutoff means a row born mid-run is not swept by accident.</p>
 *
 * <p>Deliberately not {@code final}: the scheduled method is {@code @Transactional}, and Spring
 * applies that through a subclass proxy that a final class cannot have.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ChatOutboxRetentionJob {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatOutboxRetentionJob.class);

    /** Gauge reporting how many rows are still waiting to be published. */
    static final String BACKLOG_GAUGE = "chat.outbox.pending";

    /** Outbox rows. */
    private final ChatOutboxEventRepository repository;

    /** How many days a published row is kept. */
    private final long publishedRetentionDays;

    /** How many days a failed row is kept. */
    private final long failedRetentionDays;

    /** Upper bound of ids deleted per statement. */
    private final int retentionBatchSize;

    /** Pending count from which a warning is logged. */
    private final long backlogWarnThreshold;

    /**
     * Creates the retention job.
     *
     * @param outboxRepository outbox rows.
     * @param publishedDays days a published row is kept before it may be removed.
     * @param failedDays days a failed row is kept before it may be removed.
     * @param batchSize maximum ids deleted per statement.
     * @param warnThreshold pending count that triggers the backlog warning.
     * @param meterRegistry registry the backlog gauge is bound to.
     */
    public ChatOutboxRetentionJob(final ChatOutboxEventRepository outboxRepository,
                                  @Value("${app.chat.outbox.retention-published-days:7}") final long publishedDays,
                                  @Value("${app.chat.outbox.retention-failed-days:30}") final long failedDays,
                                  @Value("${app.chat.outbox.retention-batch-size:500}") final int batchSize,
                                  @Value("${app.chat.outbox.backlog-warn-threshold:1000}") final long warnThreshold,
                                  final MeterRegistry meterRegistry) {
        this.repository = Objects.requireNonNull(outboxRepository, "outboxRepository must not be null");
        // One day is the floor: a zero would delete rows the relay is about to publish.
        this.publishedRetentionDays = Math.max(1L, publishedDays);
        this.failedRetentionDays = Math.max(1L, failedDays);
        this.retentionBatchSize = Math.max(1, batchSize);
        this.backlogWarnThreshold = Math.max(0L, warnThreshold);
        Gauge.builder(BACKLOG_GAUGE, outboxRepository, ChatOutboxRetentionJob::pendingCount)
                .description("Chat outbox rows still waiting to be published")
                .register(Objects.requireNonNull(meterRegistry, "meterRegistry must not be null"));
    }

    /**
     * Deletes the published and failed rows past their retention window and reports the backlog.
     *
     * <p>Called directly by the tests, and by the scheduler every
     * {@code app.chat.outbox.retention-interval-ms}; the two retentions are evaluated against the
     * same instant taken at the start of the run.</p>
     */
    @Scheduled(fixedDelayString = "${app.chat.outbox.retention-interval-ms:3600000}")
    @Transactional
    public void purgeAndReportBacklog() {
        final Instant now = Instant.now();
        final Instant publishedCutoff = now.minus(publishedRetentionDays, ChronoUnit.DAYS);
        final int publishedRemoved = deleteInChunks(batch -> repository.findPublishedIdsBefore(publishedCutoff, batch));
        final Instant failedCutoff = now.minus(failedRetentionDays, ChronoUnit.DAYS);
        final int failedRemoved = deleteInChunks(batch -> repository.findFailedIdsBefore(failedCutoff, batch));
        final long pending = repository.countByStatus(ChatOutboxStatus.PENDING);
        LOGGER.info("Chat outbox retention removed {} published rows (before {}) and {} failed rows (before {}); {} pending",
                publishedRemoved, publishedCutoff, failedRemoved, failedCutoff, pending);
        if (pending > backlogWarnThreshold) {
            LOGGER.warn("Chat outbox backlog is {} pending rows, above the {} warning threshold",
                    pending, backlogWarnThreshold);
        }
    }

    /**
     * Deletes every eligible row through pages of at most the configured bound.
     *
     * @param finder returns the next page of ids for the given page size.
     * @return how many rows were deleted.
     */
    private int deleteInChunks(final Function<Integer, List<UUID>> finder) {
        int deleted = 0;
        boolean more = true;
        while (more) {
            final List<UUID> ids = finder.apply(retentionBatchSize);
            more = ids.size() >= retentionBatchSize;
            if (!ids.isEmpty()) {
                repository.deleteAllByIdInBatch(ids);
                deleted += ids.size();
            }
        }
        return deleted;
    }

    /**
     * Reads the number of rows still waiting to be published.
     *
     * @param outboxRepository outbox rows.
     * @return the current pending count.
     */
    private static double pendingCount(final ChatOutboxEventRepository outboxRepository) {
        return outboxRepository.countByStatus(ChatOutboxStatus.PENDING);
    }
}
