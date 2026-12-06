package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * Ed25519 verification for CON-202 batches.
 * The message is the raw 32-byte batch hash.
 */
public final class Ed25519BatchSignatures {

    /** Base64-encoded X.509 SubjectPublicKeyInfo Ed25519 key. */
    private static final String KEY_ALGORITHM = "Ed25519";
    /** Lowercase SHA-256 hexadecimal representation. */
    private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9a-f]{64}$");
    /** Ed25519 signature size as specified by RFC 8032. */
    private static final int SIGNATURE_BYTES = 64;

    private Ed25519BatchSignatures() {
    }

    /**
     * Verifies a canonical Base64 signature over the raw batch-hash bytes.
     *
     * @param publicKeyBase64 registered SPKI-DER public key, in standard Base64
     * @param batchHash lowercase 64-character SHA-256 digest of the batch
     * @param signatureBase64 canonical Base64 Ed25519 signature
     * @return {@code true} if valid; {@code false} if malformed or mismatched
     */
    public static boolean verify(String publicKeyBase64, String batchHash, String signatureBase64) {
        try {
            if (batchHash == null || !SHA256_PATTERN.matcher(batchHash).matches()) {
                return false;
            }
            byte[] publicKeyBytes = decodeCanonicalBase64(publicKeyBase64);
            byte[] signatureBytes = decodeCanonicalBase64(signatureBase64);
            if (signatureBytes.length != SIGNATURE_BYTES) {
                return false;
            }
            KeyFactory keyFactory = KeyFactory.getInstance(KEY_ALGORITHM);
            PublicKey publicKey = keyFactory.generatePublic(new X509EncodedKeySpec(publicKeyBytes));
            Signature verifier = Signature.getInstance(KEY_ALGORITHM);
            verifier.initVerify(publicKey);
            verifier.update(HexFormat.of().parseHex(batchHash));
            return verifier.verify(signatureBytes);
        } catch (IllegalArgumentException | GeneralSecurityException exception) {
            return false;
        }
    }

    private static byte[] decodeCanonicalBase64(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            throw new IllegalArgumentException("Base64 value is required");
        }
        byte[] decoded = Base64.getDecoder().decode(encoded);
        if (!Base64.getEncoder().encodeToString(decoded).equals(encoded)) {
            throw new IllegalArgumentException("Base64 value is not in canonical padded form");
        }
        return decoded;
    }
}
