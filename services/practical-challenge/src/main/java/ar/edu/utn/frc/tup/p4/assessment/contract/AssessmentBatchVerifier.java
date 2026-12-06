package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.DateTimeException;
import java.util.regex.Pattern;

/** Verifies the batch digest before checking its Ed25519 signature. */
@SuppressWarnings("PMD.CommentSize")
public final class AssessmentBatchVerifier {

    /** Lowercase SHA-256 hexadecimal representation. */
    private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

    private AssessmentBatchVerifier() {
    }

    /**
     * Checks event hashes, the CON-202 batch hash, and the device signature with the default limits.
     *
     * @param batch candidate client batch
     * @param publicKeyBase64 registered Ed25519 SPKI-DER public key
     * @return the first verification verdict
     */
    public static BatchVerificationVerdict verify(AssessmentBatch batch, String publicKeyBase64) {
        return verify(batch, publicKeyBase64, AssessmentLimits.defaults());
    }

    /**
     * Checks event hashes, the CON-202 batch hash, and the device signature.
     *
     * @param batch candidate client batch
     * @param publicKeyBase64 registered Ed25519 SPKI-DER public key
     * @param limits configured size bounds applied before hashing
     * @return the first verification verdict
     */
    public static BatchVerificationVerdict verify(AssessmentBatch batch, String publicKeyBase64,
            AssessmentLimits limits) {
        if (batch == null) {
            return BatchVerificationVerdict.MALFORMED;
        }
        String computedBatchHash;
        try {
            computedBatchHash = AssessmentBatchHasher.computeBatchHash(batch, limits);
        } catch (AssessmentBatchLimitException exception) {
            return BatchVerificationVerdict.BATCH_TOO_LARGE;
        } catch (DateTimeException | IllegalArgumentException | NullPointerException exception) {
            return BatchVerificationVerdict.MALFORMED;
        }
        if (batch.batchHash() == null || !SHA256_PATTERN.matcher(batch.batchHash()).matches()
                || !MessageDigest.isEqual(computedBatchHash.getBytes(StandardCharsets.US_ASCII),
                batch.batchHash().getBytes(StandardCharsets.US_ASCII))) {
            return BatchVerificationVerdict.BATCH_HASH_INVALID;
        }
        if (!Ed25519BatchSignatures.verify(publicKeyBase64, computedBatchHash, batch.signature())) {
            return BatchVerificationVerdict.SIGNATURE_INVALID;
        }
        return BatchVerificationVerdict.VALID;
    }
}
