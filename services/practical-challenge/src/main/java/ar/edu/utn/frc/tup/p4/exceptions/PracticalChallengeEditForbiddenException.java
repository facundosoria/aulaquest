package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Thrown when a caller may view a practical challenge but may not edit it, for
 * example a read-only teacher of its course. Answered as 403, because the
 * challenge is visible to the caller; a challenge the caller cannot see at all
 * is answered as not found instead.
 */
public class PracticalChallengeEditForbiddenException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the id of the challenge the caller may not edit.
     * @param id the id of the challenge being edited
     */
    public PracticalChallengeEditForbiddenException(String id) {
        super("The caller may view the practical challenge " + id + " but cannot edit it");
    }
}
