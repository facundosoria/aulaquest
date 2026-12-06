package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.RequestFingerprintService;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Computes the SHA-256 fingerprint of the canonical purchase content
 * (studentId, courseId, offerId). {@code appliedPrice} is deliberately
 * excluded: it is a server-assigned snapshot, not client request content.
 * A goal contribution adds its goal and requested amount (US-9473 T03).
 */
@Service
@NoArgsConstructor
public final class RequestFingerprintServiceImpl implements RequestFingerprintService {

    /**
     * Digest algorithm used to compute the fingerprint.
     */
    private static final String ALGORITHM = "SHA-256";

    /**
     * Separator between a field's length prefix and its content.
     */
    private static final char LENGTH_PREFIX_SEPARATOR = ':';

    /**
     * Marks the canonical content of a chest purchase (US-12004 T04).
     */
    private static final String CHEST_MARKER = "CHEST";

    /**
     * {@inheritDoc}
     */
    @Override
    public String fingerprint(String studentId, String courseId, Long offerId) {
        Objects.requireNonNull(studentId, "studentId must not be null");
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(offerId, "offerId must not be null");

        String canonical = lengthPrefixed(studentId) + lengthPrefixed(courseId) + lengthPrefixed(offerId.toString());
        return sha256Hex(canonical);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String fingerprintChest(String studentId, String courseId, Long chestId) {
        Objects.requireNonNull(studentId, "studentId must not be null");
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(chestId, "chestId must not be null");

        String canonical = lengthPrefixed(studentId) + lengthPrefixed(courseId) + lengthPrefixed(CHEST_MARKER)
                + lengthPrefixed(chestId.toString());
        return sha256Hex(canonical);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String fingerprintContribution(String studentId, String courseId, Long goalId, BigDecimal amount) {
        Objects.requireNonNull(studentId, "studentId must not be null");
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(goalId, "goalId must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        String canonical = lengthPrefixed(studentId) + lengthPrefixed(courseId) + lengthPrefixed(goalId.toString())
                + lengthPrefixed(amount.stripTrailingZeros().toPlainString());
        return sha256Hex(canonical);
    }

    /**
     * Hashes a canonical string with SHA-256.
     *
     * @param canonical the canonical content
     * @return lowercase hex SHA-256 digest (64 chars)
     */
    private String sha256Hex(String canonical) {
        try {
            MessageDigest digest = MessageDigest.getInstance(ALGORITHM);
            byte[] hash = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 must be available on a standard JVM", ex);
        }
    }

    /**
     * Encodes a field as {@code <charLength>:<value>} so that no combination
     * of field values can produce an ambiguous concatenation: the decimal
     * length prefix fixes exactly how many characters belong to this field,
     * regardless of what separator-like characters the value itself contains.
     *
     * @param value field content to encode
     * @return the length-prefixed encoding of {@code value}
     */
    private String lengthPrefixed(String value) {
        return value.length() + String.valueOf(LENGTH_PREFIX_SEPARATOR) + value;
    }
}
