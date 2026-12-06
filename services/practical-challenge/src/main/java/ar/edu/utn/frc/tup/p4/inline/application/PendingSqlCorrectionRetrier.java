package ar.edu.utn.frc.tup.p4.inline.application;

import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Retries the frozen SQL corrections that Sandbox could not grade when the attempt was submitted or its deadline
 * passed. It is the automatic half of the pending state; the owning student keeps the explicit retry route. Each
 * run takes a bounded batch of attempts frozen before a grace period, so a Sandbox outage neither floods the remote
 * service nor leaves an answer ungraded forever, and a student retry that wins the race is not graded twice.
 *
 * <p>The sweeper is platform-wide and runs without a request organization: it only grades each attempt it reads
 * against that attempt's own pinned answer, and never creates a row or returns another organization's data.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.sql.pending-retry", name = "enabled", havingValue = "true",
        matchIfMissing = true)
@SuppressWarnings("PMD.CommentSize")
public class PendingSqlCorrectionRetrier {

    /** Frozen attempts that may still await a correction. */
    private final InlineAttemptService attempts;

    /** The SQL switch; the sweeper does nothing while the feature is off. */
    private final SqlFeature sql;

    /** Maximum attempts retried by one run. */
    private final int batchSize;

    /** How long an attempt must stay pending before the sweeper tries it, so the freeze path gets the first chance. */
    private final Duration grace;

    /**
     * Creates the sweeper.
     * @param inlineAttempts the inline attempt use cases
     * @param sqlFeature the SQL switch
     * @param maxPerRun maximum attempts retried by one run
     * @param pendingGrace how long an attempt must stay pending before the sweeper tries it
     */
    public PendingSqlCorrectionRetrier(InlineAttemptService inlineAttempts, SqlFeature sqlFeature,
            @Value("${app.sql.pending-retry.batch-size:25}") int maxPerRun,
            @Value("${app.sql.pending-retry.grace:PT1M}") Duration pendingGrace) {
        this.attempts = inlineAttempts;
        this.sql = sqlFeature;
        this.batchSize = maxPerRun;
        this.grace = pendingGrace;
    }

    /**
     * Retries the pending corrections, in one bounded batch. A failure on one attempt is logged and never stops the
     * others; the next run picks it up again.
     */
    @Scheduled(initialDelayString = "${app.sql.pending-retry.initial-delay:PT1M}",
            fixedDelayString = "${app.sql.pending-retry.interval:PT5M}")
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public void retryPending() {
        if (!sql.isEnabled()) {
            return;
        }
        List<String> pending = attempts.pendingCorrectionIds(Instant.now().minus(grace), batchSize);
        int graded = 0;
        for (String attemptId : pending) {
            try {
                if (attempts.retryPendingCorrection(attemptId)) {
                    graded++;
                }
            } catch (RuntimeException stillPending) {
                log.warn("Pending SQL correction of attempt {} was not retried: {}", attemptId,
                        stillPending.getClass().getSimpleName());
            }
        }
        if (graded > 0) {
            log.info("Pending SQL correction sweep graded {} attempt(s)", graded);
        }
    }
}
