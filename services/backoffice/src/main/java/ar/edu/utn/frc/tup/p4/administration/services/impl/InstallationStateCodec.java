package ar.edu.utn.frc.tup.p4.administration.services.impl;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Generates the single-use installation state and hashes values for storage.
 * The hash is not reversible, so a database leak does not reveal a usable state.
 */
@Component
public class InstallationStateCodec {

    /** Random bytes of a state: 256 bits. */
    private static final int STATE_BYTES = 32;

    /** Encoded length of a state: 32 bytes in unpadded base64url. */
    private static final int STATE_ENCODED_LENGTH = 43;

    /** Hash algorithm. */
    private static final String HASH_ALGORITHM = "SHA-256";

    /** Source of randomness. */
    private final SecureRandom secureRandom;

    /**
     * Creates the codec with a strong random source.
     */
    public InstallationStateCodec() {
        this.secureRandom = new SecureRandom();
    }

    /**
     * Generates a cryptographically random, URL-safe state.
     * @return the plain state; it must only travel in the authorization URL
     */
    public String generate() {
        byte[] bytes = new byte[STATE_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * Tells whether a value has the exact shape of a generated state before it
     * reaches the repository.
     * @param state candidate state
     * @return true when it is 32 bytes encoded as unpadded base64url
     */
    public boolean isWellFormed(String state) {
        if (state == null || state.length() != STATE_ENCODED_LENGTH) {
            return false;
        }
        try {
            return Base64.getUrlDecoder().decode(state).length == STATE_BYTES;
        } catch (IllegalArgumentException invalidBase64) {
            return false;
        }
    }

    /**
     * Hashes a value with SHA-256.
     * @param value value to hash
     * @return lowercase hex of the digest
     */
    public String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance(HASH_ALGORITHM);
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(HASH_ALGORITHM + " is not available", e);
        }
    }
}
