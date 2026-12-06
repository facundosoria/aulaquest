package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewArchiveJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSessionJpaRepository;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Removes the review sessions and the archived submissions that are past their retention.
 *
 * <p>An archive is only a working copy of a frozen submission: the submission itself lives in the
 * repository, so deleting the ZIP never loses a delivery and a new code rebuilds it on demand. That
 * is why the archive is kept for days and the small session row for months.</p>
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class ReviewRetentionSweeper {

    /** Archives of earlier review codes. */
    private final ReviewArchiveJpaRepository archives;

    /** Review sessions and their codes. */
    private final ReviewSessionJpaRepository sessions;

    /** Time source. */
    private final Clock clock;

    /** How long the archived submission of a review keeps its bytes. */
    private final Duration archiveRetention;

    /** How long the session row (code digest, teacher, expiry) is kept for audit. */
    private final Duration sessionRetention;

    /**
     * Creates the sweeper.
     * @param archiveRepository stored archives
     * @param sessionRepository review sessions
     * @param timeSource time source
     * @param archivesKept how long an archive is kept
     * @param sessionsKept how long a session is kept
     */
    public ReviewRetentionSweeper(ReviewArchiveJpaRepository archiveRepository,
            ReviewSessionJpaRepository sessionRepository, Clock timeSource,
            @Value("${app.assessment.review.archive-retention:14d}") Duration archivesKept,
            @Value("${app.assessment.review.session-retention:90d}") Duration sessionsKept) {
        this.archives = archiveRepository;
        this.sessions = sessionRepository;
        this.clock = timeSource;
        this.archiveRetention = archivesKept;
        this.sessionRetention = sessionsKept;
    }

    /**
     * Deletes the archives and sessions past their retention. Archives go first: a session whose ZIP
     * is gone can still be read from the authoring routes.
     */
    @Scheduled(initialDelayString = "${app.assessment.review.sweep-initial-delay:PT5M}",
            fixedDelayString = "${app.assessment.review.sweep-interval:PT1H}")
    @Transactional
    public void sweep() {
        Instant now = clock.instant();
        Instant archiveCutoff = now.minus(archiveRetention);
        Instant sessionCutoff = now.minus(sessionRetention);
        long removedArchives = archives.deleteByCreatedAtBefore(archiveCutoff);
        long removedSessions = sessions.deleteByCreatedAtBefore(sessionCutoff);
        if (removedArchives > 0 || removedSessions > 0) {
            log.info("REVIEW_RETENTION_SWEEP archives={} sessions={} archiveCutoff={} sessionCutoff={}",
                    removedArchives, removedSessions, archiveCutoff, sessionCutoff);
        }
    }
}
