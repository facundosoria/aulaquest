package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Indicates that the challenge current version cannot be resolved. */
public class ChallengeVersionUnavailableException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /** Creates a current-version conflict. */
    public ChallengeVersionUnavailableException() {
        super("CHALLENGE_VERSION_UNAVAILABLE", HttpStatus.CONFLICT,
                "Challenge current version is unavailable");
    }

    /** Creates a current-version conflict from the resolution failure.
     * @param cause failure raised while resolving the current version
     */
    public ChallengeVersionUnavailableException(Throwable cause) {
        super("CHALLENGE_VERSION_UNAVAILABLE", HttpStatus.CONFLICT,
                "Challenge current version is unavailable", cause);
    }
}
