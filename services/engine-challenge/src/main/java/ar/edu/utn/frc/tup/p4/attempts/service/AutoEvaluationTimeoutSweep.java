package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Closes theoretical attempts whose automatic correction never answered.
 *
 * <p>A theoretical challenge is corrected in seconds. When the correction hangs,
 * the attempt stays {@code SUBMITTED} and the life it holds stays reserved in
 * Accounting, so the student cannot play anything else while the counter still
 * shows lives. Past {@code app.correction.auto-evaluation.timeout-minutes} the
 * attempt closes without a verdict, its hold is released and the attempt does
 * not consume the retry budget.
 *
 * <p>The correction still gets one chance through the reconciler: a result whose
 * callback was lost is finalized instead of dropped.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AutoEvaluationTimeoutSweep {
    /** Lifecycle outcome logger. */
    private static final Logger LOGGER =
            LoggerFactory.getLogger(AutoEvaluationTimeoutSweep.class);

    /** Overdue automatic-correction query. */
    private final AttemptRepository attempts;
    /** Isolated closure operation. */
    private final AttemptExceptionalClosure closures;
    /** Optional reconciler that finalizes a correction whose callback was lost. */
    private final TheoreticalCorrectionReconciler reconciler;
    /** Deadline of an automatic correction, counted from the submission. */
    private final Duration timeout;
    /** Clock used to calculate the deadline. */
    private final Clock clock;

    /**
     * Creates the sweep with the configured automatic-correction deadline.
     *
     * @param attemptRepository overdue attempt query
     * @param exceptionalClosure isolated closure operation
     * @param correctionReconciler optional reconciler, when its slice is composed
     * @param timeoutMinutes minutes a correction may take before closing
     * @param timeSource clock used to calculate the deadline
     */
    @Autowired
    public AutoEvaluationTimeoutSweep(
            AttemptRepository attemptRepository,
            AttemptExceptionalClosure exceptionalClosure,
            @Autowired(required = false) TheoreticalCorrectionReconciler correctionReconciler,
            @Value("${app.correction.auto-evaluation.timeout-minutes:15}") long timeoutMinutes,
            Clock timeSource) {
        attempts = attemptRepository;
        closures = exceptionalClosure;
        reconciler = correctionReconciler;
        timeout = Duration.ofMinutes(Math.max(1L, timeoutMinutes));
        clock = timeSource;
    }

    /**
     * Closes every theoretical attempt waiting past the correction deadline.
     *
     * @return how many attempts this run closed
     */
    public int expireOverdue() {
        LocalDateTime cutoff = LocalDateTime.now(clock).minus(timeout);
        List<AttemptEntity> overdue = attempts.findOverdueByChallengeType(
                AttemptStatus.SUBMITTED, cutoff, ChallengeType.THEORETICAL);
        int closed = 0;
        for (AttemptEntity attempt : overdue) {
            try {
                if (!attempts.isAutomaticTheoreticalCorrection(attempt.getId())) {
                    continue;
                }
                if (reconciler != null && reconciler.tryRecoverCorrection(
                        attempt.getId(),
                        Boolean.TRUE.equals(attempt.getFinalizationPending()))) {
                    continue;
                }
                // Tema 04 decides per attempt: an open answer leaves it waiting for a professor even
                // when the version is AUTOMATIC. That wait has its own, longer deadline.
                if (reconciler != null && reconciler.awaitsManualCorrection(attempt.getId())) {
                    continue;
                }
                if (closures.closeAutoEvaluationAsExpired(attempt.getId(), cutoff)) {
                    closed++;
                }
            } catch (RuntimeException failure) {
                // The next run retries it: one failure never stops the sweep.
                LOGGER.error("AUTO_EVALUATION_TIMEOUT_FAILED attemptId={}",
                        attempt.getId(), failure);
            }
        }
        return closed;
    }
}
