package ar.edu.utn.frc.tup.p4.shared.error;

import java.util.UUID;

/** An archived challenge cannot be edited (G09-HU06). */
public class ArchivedChallengeConflictException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception for an attempt to edit an archived challenge.
     *
     * @param challengeId archived challenge identifier
     */
    public ArchivedChallengeConflictException(UUID challengeId) {
        super("Challenge " + challengeId + " is archived and cannot be edited");
    }
}
