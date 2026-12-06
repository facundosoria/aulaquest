package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;

/**
 * Thrown when a challenge is created with a type that has no working flow
 * yet. It is raised before any repository is created.
 */
public class UnsupportedChallengeTypeException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception for the rejected type.
     * @param type the challenge type that is not supported
     */
    public UnsupportedChallengeTypeException(ChallengeType type) {
        super("The challenge type " + type + " is not supported yet");
    }
}
