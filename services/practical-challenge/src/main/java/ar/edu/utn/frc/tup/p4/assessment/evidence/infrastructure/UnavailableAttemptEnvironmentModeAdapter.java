package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptEnvironmentModePort;

import org.springframework.stereotype.Component;

/**
 * Stands in until the challenge configuration version is pinned on the session
 * (SES-017, Q3). It never guesses the mode: an attempt whose mode cannot be proven
 * is reported as {@code UNKNOWN}, which the read path treats as not environment.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class UnavailableAttemptEnvironmentModeAdapter implements AttemptEnvironmentModePort {

    @Override
    public EnvironmentMode modeOf(String attemptId) {
        // Pending (SES-017, Q3): resolve from the challenge configuration version pinned when the session
        // started. There is no such column on assessment_sessions yet and the configuration lives with
        // T02 (CON-400), so the mode is unknown and never assumed to be environment.
        return EnvironmentMode.UNKNOWN;
    }
}
