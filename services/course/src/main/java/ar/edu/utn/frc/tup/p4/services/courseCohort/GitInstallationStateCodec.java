package ar.edu.utn.frc.tup.p4.services.courseCohort;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * Generates high-entropy installation states and hashes them before storage.
 * The raw state is only returned to the caller that starts the flow.
 */
@Component
public class GitInstallationStateCodec {

    /** Number of random bytes used by a state (256 bits). */
    private static final int STATE_BYTES = 32;

    /** Length of the URL-safe, unpadded base64 state. */
    public static final int STATE_LENGTH = 43;

    /** Length of a lowercase SHA-256 hash in hexadecimal characters. */
    public static final int HASH_LENGTH = 64;

    /** Accepted shape of a raw state. */
    private static final Pattern STATE_PATTERN = Pattern.compile("[A-Za-z0-9_-]{" + STATE_LENGTH + "}");

    /** URL-safe encoder without padding. */
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    /** Source of randomness for state generation. */
    private final SecureRandom random;

    /**
     * Creates a codec with its own cryptographically strong random source.
     */
    public GitInstallationStateCodec() {
        this.random = new SecureRandom();
    }

    /**
     * Generates a new high-entropy state token.
     *
     * @return URL-safe state with 256 bits of entropy
     */
    public String newState() {
        byte[] bytes = new byte[STATE_BYTES];
        this.random.nextBytes(bytes);
        return ENCODER.encodeToString(bytes);
    }

    /**
     * Computes the lowercase SHA-256 hash of a state.
     *
     * @param state raw state token
     * @return 64-character lowercase hexadecimal hash
     */
    public String hash(String state) {
        if (state == null) {
            throw new IllegalArgumentException("State is required");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(state.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    /**
     * Tells whether a raw state has the expected shape.
     *
     * @param state raw state token, possibly null
     * @return true when the state is well formed
     */
    public boolean isWellFormed(String state) {
        return state != null && STATE_PATTERN.matcher(state).matches();
    }
}
