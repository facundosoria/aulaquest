package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Closes, with a neutral AI adjustment, the attempts that wait for a tutor result nobody announced.
 *
 * <p>An attempt that had its tutor enabled waits for a terminal tutor result even when Tema 05 never
 * announced the evaluation. If nothing was announced for it within the configured timeout, no
 * evaluation is known to be running, so holding it for the whole correction deadline only delays the
 * student. An attempt with any stored AI fact (an announcement, for instance) keeps the correction
 * deadline because its evaluation is in progress; the regular overdue phase of the expiration sweep
 * handles it.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class SilentAiWaitExpiration {

    /** Failure logger for per-attempt isolation. */
    private static final Logger LOGGER = LoggerFactory.getLogger(SilentAiWaitExpiration.class);

    /** Attempt query source. */
    private final AttemptRepository attempts;
    /** Deferred reward finalizer that closes an attempt neutrally once its wait is over. */
    private final AttemptRewardFinalizer aiFinalizer;
    /** Cap for a silent wait. */
    private final AttemptAiWaitProperties settings;
    /** Clock used to compute the cutoff. */
    private final Clock clock;

    /**
     * Creates the phase.
     * @param attemptRepository attempt query source
     * @param rewardFinalizer deferred reward finalizer
     * @param waitProperties tutor AI wait switch and timeout
     * @param timeSource clock used for the cutoff
     */
    @Autowired
    public SilentAiWaitExpiration(AttemptRepository attemptRepository, AttemptRewardFinalizer rewardFinalizer,
            AttemptAiWaitProperties waitProperties, Clock timeSource) {
        attempts = attemptRepository;
        aiFinalizer = rewardFinalizer;
        settings = waitProperties;
        clock = timeSource;
    }

    /**
     * Closes the attempts whose silent wait outlived the timeout.
     * Each attempt is revalidated and closed in its own transaction, and one failure never stops the rest.
     * @return number of attempts closed by this phase
     */
    public long expire() {
        Duration timeout = settings.getSilentTimeout();
        if (timeout.isZero() || timeout.isNegative()) {
            return 0;
        }
        LocalDateTime cutoff = LocalDateTime.now(clock).minus(timeout);
        long closed = 0;
        for (AttemptEntity attempt : attempts.findOverdueAiPending(AttemptStatus.SUBMITTED, cutoff)) {
            try {
                if (!announced(attempt)
                        && aiFinalizer.finalizeSilentWait(attempt.getId(), cutoff)) {
                    closed++;
                }
            } catch (Exception exception) {
                LOGGER.error("ATTEMPT_SILENT_AI_WAIT_EXPIRATION_FAILED attemptId={}", attempt.getId(), exception);
            }
        }
        return closed;
    }

    /** An evaluation is announced once any AI fact is stored for the attempt.
     * @param attempt attempt that waits for its AI evaluation
     * @return true when at least one AI fact is stored for the attempt
     */
    private boolean announced(AttemptEntity attempt) {
        return aiFinalizer.resolveAiInput(attempt.getId(), null).state()
                != AttemptRewardFinalizer.AiInputState.UNANNOUNCED;
    }
}
