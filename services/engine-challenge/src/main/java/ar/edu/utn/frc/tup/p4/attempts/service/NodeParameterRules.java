package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.model.NodeCustomParameters;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.Instant;
import java.time.ZoneId;

/**
 * Precedence between the pinned challenge version and the node-level overrides the
 * Roadmap gate reports (#302).
 *
 * <p>Node-level overrides win over the pinned challenge version, but never over the platform
 * or cohort policy: the cohort keeps its veto (AI disabled, retry ceiling) and every override
 * is frozen on the attempt when it opens, so a later node reconfiguration never rewrites a
 * running attempt.
 */
@SuppressWarnings("PMD.CommentSize")
public final class NodeParameterRules {

    /** Matches the V38 closes_at backfill into zoneless due_date values. */
    private static final ZoneId RESULTS_DEADLINE_ZONE = ZoneId.of("America/Argentina/Buenos_Aires");

    private NodeParameterRules() {
    }

    /** Resolves the effective session time limit at opening time.
     * @param version pinned academic version
     * @param node node overrides reported by the gate, or null
     * @return the node limit when it is positive, otherwise the version value
     */
    public static Integer timeLimitMinutes(ChallengeVersionEntity version, NodeCustomParameters node) {
        if (node != null && node.timeLimitMinutes() != null && node.timeLimitMinutes() > 0) {
            return node.timeLimitMinutes();
        }
        return version.getTimeLimitMinutes();
    }

    /** Resolves the effective session time limit of an already-opened attempt.
     * @param version version pinned to the attempt
     * @param attempt attempt carrying the frozen node overrides
     * @return the frozen node limit, otherwise the version value
     */
    public static Integer timeLimitMinutes(ChallengeVersionEntity version, AttemptEntity attempt) {
        if (attempt != null && attempt.getNodeTimeLimitMinutes() != null) {
            return attempt.getNodeTimeLimitMinutes();
        }
        return version.getTimeLimitMinutes();
    }

    /** Resolves the effective retry budget at opening time.
     * @param version pinned academic version
     * @param node node overrides reported by the gate, or null
     * @return the node budget when reported, otherwise the version budget
     */
    public static int retries(ChallengeVersionEntity version, NodeCustomParameters node) {
        if (node != null && node.allowedRetries() != null && node.allowedRetries() >= 0) {
            return node.allowedRetries();
        }
        return retriesOfVersion(version);
    }

    /** Whether an exam attempt already closed, so its feedback may become visible.
     * An exam without any deadline has nothing left to wait for and is treated as closed.
     * @param attempt attempt carrying the frozen node overrides
     * @param version version pinned to the attempt
     * @param clock application clock
     * @return true when the exam's effective end is in the past
     */
    public static boolean examClosed(AttemptEntity attempt, ChallengeVersionEntity version, Clock clock) {
        Instant close = examCloseInstant(attempt, version, clock);
        return close == null || !clock.instant().isBefore(close);
    }

    /** Applies the same student result embargo to individual and aggregated reads.
     * @param attempt persisted attempt including the canonical exam flag
     * @param version pinned academic version, when available
     * @param clock decision clock
     * @return whether academic results must stay hidden
     */
    public static boolean resultsHidden(AttemptEntity attempt, ChallengeVersionEntity version, Clock clock) {
        if (attempt.getResultsPublishedAt() != null) {
            return false;
        }
        if (isExam(attempt) && version != null && version.getResultsVisibility() == ResultsVisibility.IMMEDIATE) {
            return false;
        }
        if (isExam(attempt) && !examClosed(attempt, version, clock)) {
            return true;
        }
        if (version == null || version.getResultsVisibility() != ResultsVisibility.AFTER_CLOSE) {
            return false;
        }
        return !version.getResultsVisibility().isVisibleAt(afterCloseInstant(attempt, version), clock.instant());
    }

    /**
     * Instant when the student will be able to see the attempt's result, consistent with
     * {@link #resultsHidden(AttemptEntity, ChallengeVersionEntity, Clock)}.
     *
     * @param attempt persisted attempt including the canonical exam flag
     * @param version pinned academic version, when available
     * @param clock decision clock
     * @return visibility instant when the result is hidden with a known deadline, or {@code null}
     */
    public static Instant resultsVisibleAt(AttemptEntity attempt, ChallengeVersionEntity version, Clock clock) {
        if (attempt.getResultsPublishedAt() != null) {
            return null;
        }
        if (isExam(attempt) && version != null && version.getResultsVisibility() == ResultsVisibility.IMMEDIATE) {
            return null;
        }
        if (isExam(attempt)) {
            Instant examClose = examCloseInstant(attempt, version, clock);
            if (examClose != null && clock.instant().isBefore(examClose)) {
                return examClose;
            }
        }
        if (version == null || version.getResultsVisibility() != ResultsVisibility.AFTER_CLOSE) {
            return null;
        }
        Instant close = afterCloseInstant(attempt, version);
        return version.getResultsVisibility().isVisibleAt(close, clock.instant()) ? null : close;
    }

    private static boolean isExam(AttemptEntity attempt) {
        return attempt.isExam() || Boolean.TRUE.equals(attempt.getNodeExamMode());
    }

    private static Instant examCloseInstant(AttemptEntity attempt, ChallengeVersionEntity version, Clock clock) {
        LocalDateTime close = AttemptExpirationPolicy.effectiveEnd(attempt.getExpiresAt(), attempt, version);
        return close == null ? null : close.atZone(clock.getZone()).toInstant();
    }

    private static Instant afterCloseInstant(AttemptEntity attempt, ChallengeVersionEntity version) {
        LocalDateTime attemptClose = AttemptExpirationPolicy.attemptClose(attempt, version);
        return attemptClose == null ? null : attemptClose.atZone(RESULTS_DEADLINE_ZONE).toInstant();
    }

    private static int retriesOfVersion(ChallengeVersionEntity version) {
        return version.getRetries() == null ? 0 : version.getRetries();
    }
}
