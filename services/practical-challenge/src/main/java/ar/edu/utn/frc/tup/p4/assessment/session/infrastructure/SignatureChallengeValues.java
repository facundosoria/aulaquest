package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Random values of the device proof challenges (CON-209), shared by the in-memory and the
 * PostgreSQL stores so both hand the app the same kind of value.
 */
@SuppressWarnings("PMD.CommentSize")
final class SignatureChallengeValues {

    /** Number of random bytes of a challenge value. */
    private static final int CHALLENGE_BYTES = 32;

    /** Source of randomness. */
    private static final SecureRandom RANDOM = new SecureRandom();

    private SignatureChallengeValues() {
    }

    /**
     * Draws a fresh challenge value.
     * @return 32 random bytes, Base64 URL encoded without padding (43 characters)
     */
    static String newValue() {
        byte[] bytes = new byte[CHALLENGE_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
