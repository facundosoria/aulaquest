package ar.edu.utn.frc.tup.p4.shared.error;

import java.util.UUID;

/** The caller is not the challenge owner nor an ADMIN (G09-HU06). */
public class ChallengeOwnershipException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception for a challenge that does not belong to the caller.
     *
     * @param challengeId challenged operated on without ownership
     */
    public ChallengeOwnershipException(UUID challengeId) {
        super("Challenge " + challengeId + " does not belong to the authenticated professor");
    }
}
