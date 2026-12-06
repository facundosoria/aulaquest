package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * Verifies the device proof that rides on the Git transport (GIT-018, CON-209).
 * The app signs the single-use challenge with the private half of the key it
 * registered at pairing; the proxy verifies it against the canonical SPKI key
 * of the session. Any malformed value simply fails: the caller answers
 * {@code device-proof-invalid}.
 */
public final class GitDeviceProof {

    /** Ed25519 algorithm name. */
    private static final String ALGORITHM = "Ed25519";
    /** Canonical Ed25519 SubjectPublicKeyInfo DER prefix. */
    private static final byte[] SPKI_PREFIX = java.util.HexFormat.of().parseHex("302a300506032b6570032100");
    /** Length of a raw Ed25519 public key in bytes. */
    private static final int RAW_KEY_LENGTH = 32;

    private GitDeviceProof() {
    }

    /**
     * Verifies a signature over the challenge.
     * @param publicKeyBase64 the canonical SPKI DER pairing key in Base64
     * @param challenge the challenge text the app signed as UTF-8
     * @param signatureBase64 the Ed25519 signature in Base64
     * @return true only when the signature is valid for that key and challenge
     */
    public static boolean verify(String publicKeyBase64, String challenge, String signatureBase64) {
        try {
            if (challenge == null || signatureBase64 == null || signatureBase64.isBlank()) {
                return false;
            }
            PublicKey publicKey = publicKey(publicKeyBase64);
            Signature verifier = Signature.getInstance(ALGORITHM);
            verifier.initVerify(publicKey);
            verifier.update(challenge.getBytes(StandardCharsets.UTF_8));
            return verifier.verify(Base64.getDecoder().decode(signatureBase64));
        } catch (IllegalArgumentException | GeneralSecurityException invalid) {
            return false;
        }
    }

    private static PublicKey publicKey(String publicKeyBase64) throws GeneralSecurityException {
        byte[] spki = Base64.getDecoder().decode(publicKeyBase64);
        if (spki.length != SPKI_PREFIX.length + RAW_KEY_LENGTH
                || !java.util.Arrays.equals(SPKI_PREFIX,
                java.util.Arrays.copyOf(spki, SPKI_PREFIX.length))
                || !Base64.getEncoder().encodeToString(spki).equals(publicKeyBase64)) {
            throw new IllegalArgumentException("Malformed canonical Ed25519 SPKI key");
        }
        return KeyFactory.getInstance(ALGORITHM).generatePublic(new X509EncodedKeySpec(spki));
    }
}
