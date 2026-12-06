package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.Signature;

/**
 * The Ed25519 public key a device registers when it pairs.
 *
 * @param publicKey the key, ready to verify signatures
 * @param base64 the raw 32 bytes in base64, as stored and as sent by the app
 * @param keyId lowercase hex SHA-256 of the raw key, which identifies it
 */
public record DeviceKey(PublicKey publicKey, String base64, String keyId) {

    /** Base64 encoded ASN.1 SubjectPublicKeyInfo prefix for Ed25519. */
    private static final byte[] SPKI_PREFIX = java.util.HexFormat.of()
            .parseHex("302a300506032b6570032100");

    /** Algorithm of the signatures. */
    private static final String ALGORITHM = "Ed25519";
    /** Length of an Ed25519 raw public key in bytes. */
    private static final int RAW_KEY_LENGTH = 32;

    /**
     * Checks a signature made with the private half of this key.
     * @param message the signed bytes
     * @param signature the 64 byte signature
     * @return true when the signature is valid for this key and message
     */
    public boolean verify(byte[] message, byte[] signature) {
        try {
            Signature verifier = Signature.getInstance(ALGORITHM);
            verifier.initVerify(publicKey);
            verifier.update(message);
            return verifier.verify(signature);
        } catch (GeneralSecurityException invalid) {
            return false;
        }
    }

    /**
     * Returns the canonical X.509 SubjectPublicKeyInfo DER representation.
     * @return base64-encoded SPKI DER
     */
    public String spkiBase64() {
        byte[] encoded = java.util.Base64.getDecoder().decode(base64);
        if (encoded.length == SPKI_PREFIX.length + RAW_KEY_LENGTH
                && java.util.Arrays.equals(SPKI_PREFIX, java.util.Arrays.copyOf(encoded, SPKI_PREFIX.length))) {
            return base64;
        }
        byte[] raw = encoded;
        byte[] spki = java.util.Arrays.copyOf(SPKI_PREFIX, SPKI_PREFIX.length + raw.length);
        System.arraycopy(raw, 0, spki, SPKI_PREFIX.length, raw.length);
        return java.util.Base64.getEncoder().encodeToString(spki);
    }

    /**
     * Returns the canonical raw key for a stored-record-only compatibility path.
     * @return raw 32-byte Ed25519 key in Base64
     */
    public String rawBase64ForStoredRecordCompatibility() {
        return base64;
    }
}
