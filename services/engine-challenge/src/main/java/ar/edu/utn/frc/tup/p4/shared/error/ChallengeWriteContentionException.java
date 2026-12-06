package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Indicates a bounded PostgreSQL wait for a challenge writer has expired. */
public class ChallengeWriteContentionException extends AttemptBusinessException {
    private static final long serialVersionUID = 1L;

    /** Preserves the lock failure while returning a sanitized availability error.
     * @param cause PostgreSQL lock-timeout failure
     */
    public ChallengeWriteContentionException(Throwable cause) {
        super("CHALLENGE_WRITE_CONTENTION", HttpStatus.SERVICE_UNAVAILABLE,
                "The challenge is temporarily busy; retry the operation later", cause);
    }
}
