package ar.edu.utn.frc.tup.p4.shared.api.challenges;

/**
 * Shared text limits for challenge payloads.
 * Bean validation rejects longer values before database limits apply.
 */
public final class ChallengeTextLimits {

    /** Maximum length for challenge text fields. */
    public static final int MAX_LENGTH = 100;

    /** Maximum length of the stored HTML challenge description, including markup. */
    public static final int DESCRIPTION_MAX_LENGTH = 20000;

    /** Maximum length of a catalog comment; the column is VARCHAR(500) (G09-HU48). */
    public static final int COMMENT_MAX_LENGTH = 500;

    private ChallengeTextLimits() {
    }
}
