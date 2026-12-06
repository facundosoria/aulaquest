package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

/**
 * Tells whether an attempt runs in assessment environment mode (SES-017, Q3). The
 * mode is derived from the challenge configuration version pinned when the session
 * started; it is never the session row itself.
 */
public interface AttemptEnvironmentModePort {

    /**
     * Resolves the environment mode of an attempt.
     * @param attemptId the attempt
     * @return the mode
     */
    EnvironmentMode modeOf(String attemptId);

    /** How an attempt relates to the assessment environment. */
    enum EnvironmentMode {
        /** Pinned in environment mode; its evidence is retained and stays readable. */
        ENVIRONMENT,
        /** Created outside the environment; it uses the legacy flow. */
        LEGACY,
        /** The mode cannot be resolved yet; treated as not environment. */
        UNKNOWN
    }
}
