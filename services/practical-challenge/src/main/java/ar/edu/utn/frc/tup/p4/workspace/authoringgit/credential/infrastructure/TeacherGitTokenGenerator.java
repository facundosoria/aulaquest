package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Generates opaque high-entropy tokens for bootstraps and device credentials.
 * Thirty-two random bytes are encoded as URL-safe base64; the token is shown
 * once and only its SHA-256 is ever stored.
 */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class TeacherGitTokenGenerator {

    /** Number of random bytes of a token. */
    private static final int TOKEN_BYTES = 32;

    /** Cryptographically strong source of randomness. */
    private final SecureRandom random = new SecureRandom();

    /**
     * Generates a token.
     * @return a URL-safe token with no padding
     */
    public String generate() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
