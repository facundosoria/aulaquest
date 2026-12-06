package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Hashes opaque tokens with SHA-256, hex encoded. A bearer with 256 bits of
 * entropy does not need a slow password hash, and only the hash is persisted.
 */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class TeacherGitTokenHasher {

    /** Algorithm used for the token hash. */
    private static final String ALGORITHM = "SHA-256";

    /**
     * Hashes a token.
     * @param token the clear token
     * @return the lowercase hex SHA-256 of the token
     */
    public String hash(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance(ALGORITHM);
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
