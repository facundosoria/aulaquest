package ar.edu.utn.frc.tup.p4.attempts.service;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Configuration properties gating deferred AI evaluation wait behavior.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class AttemptAiWaitProperties {

    /** Default cap, in minutes, for a wait that nobody announced. */
    public static final long DEFAULT_SILENT_TIMEOUT_MINUTES = 60L;

    /** Whether waiting for tutor-enabled unannounced AI evaluation is enabled. */
    private final boolean tutorWaitEnabled;
    /** Longest wait, measured from the submission, for an evaluation that nobody announced. */
    private final Duration silentTimeout;

    /**
     * Creates the AI wait configuration properties.
     *
     * @param tutorWaitEnabledFlag whether waiting for tutor-enabled unannounced AI evaluation is enabled
     * @param silentTimeoutMinutes longest wait in minutes for an unannounced evaluation; zero or negative
     *        disables the cap
     */
    @Autowired
    public AttemptAiWaitProperties(
            @Value("${app.correction.ai-wait.tutor-enabled:false}") boolean tutorWaitEnabledFlag,
            @Value("${app.correction.ai-wait.silent-timeout-minutes:60}") long silentTimeoutMinutes) {
        this.tutorWaitEnabled = tutorWaitEnabledFlag;
        this.silentTimeout = Duration.ofMinutes(silentTimeoutMinutes);
    }

    /**
     * Creates AI wait properties with the default cap.
     *
     * @param tutorWaitEnabledFlag whether waiting for tutor-enabled unannounced AI evaluation is enabled
     */
    public AttemptAiWaitProperties(boolean tutorWaitEnabledFlag) {
        this(tutorWaitEnabledFlag, DEFAULT_SILENT_TIMEOUT_MINUTES);
    }

    /**
     * Creates default AI wait properties with waiting disabled.
     */
    public AttemptAiWaitProperties() {
        this(false);
    }

    /**
     * Returns whether waiting for tutor-enabled unannounced AI evaluation is enabled.
     *
     * @return true when waiting for tutor-enabled unannounced AI evaluation is enabled
     */
    public boolean isTutorWaitEnabled() {
        return tutorWaitEnabled;
    }

    /**
     * Returns the longest wait for an AI evaluation that nobody announced.
     *
     * @return timeout measured from the submission; zero or negative means there is no cap
     */
    public Duration getSilentTimeout() {
        return silentTimeout;
    }
}
