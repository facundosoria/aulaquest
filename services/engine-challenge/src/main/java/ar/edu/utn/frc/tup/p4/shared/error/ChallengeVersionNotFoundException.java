package ar.edu.utn.frc.tup.p4.shared.error;

/** The requested challenge version does not exist (G09-HU06). */
public class ChallengeVersionNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception for a version that does not exist.
     *
     * @param message human-readable detail of which version was looked up
     */
    public ChallengeVersionNotFoundException(String message) {
        super(message);
    }
}
