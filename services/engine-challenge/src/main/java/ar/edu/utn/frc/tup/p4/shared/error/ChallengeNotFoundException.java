package ar.edu.utn.frc.tup.p4.shared.error;

import java.util.UUID;
import org.springframework.http.HttpStatus;

/** Indicates that the requested challenge does not exist. */
public class ChallengeNotFoundException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /** Creates a not-found error.
     * @param challengeId missing challenge identifier
     */
    public ChallengeNotFoundException(UUID challengeId) {
        super("CHALLENGE_NOT_FOUND", HttpStatus.NOT_FOUND,
                "Challenge not found: " + challengeId);
    }
}
