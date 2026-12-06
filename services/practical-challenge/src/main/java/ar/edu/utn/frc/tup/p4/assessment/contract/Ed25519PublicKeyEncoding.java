package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.util.Base64;

/** Converts a pairing key to the shared contract's SPKI-DER form. */
public final class Ed25519PublicKeyEncoding {

    /** DER SubjectPublicKeyInfo prefix for an Ed25519 raw public key. */
    private static final byte[] ED25519_SPKI_PREFIX = java.util.HexFormat.of()
            .parseHex("302a300506032b6570032100");
    /** RFC 8032 Ed25519 public key size. */
    private static final int RAW_KEY_BYTES = 32;

    private Ed25519PublicKeyEncoding() {
    }

    /**
     * Converts canonical Base64 raw key bytes to Base64 X.509 SPKI DER.
     *
     * @param rawPublicKeyBase64 canonical Base64 encoding of the 32-byte pairing key
     * @return canonical Base64 encoding of the SPKI-DER public key
     * @throws IllegalArgumentException when the raw key encoding is malformed
     */
    public static String rawToSpkiBase64ForStoredRecordCompatibility(String rawPublicKeyBase64) {
        if (rawPublicKeyBase64 == null || rawPublicKeyBase64.isBlank()) {
            throw new IllegalArgumentException("Raw Ed25519 public key is required");
        }
        byte[] raw = Base64.getDecoder().decode(rawPublicKeyBase64);
        if (raw.length != RAW_KEY_BYTES || !Base64.getEncoder().encodeToString(raw).equals(rawPublicKeyBase64)) {
            throw new IllegalArgumentException("Raw Ed25519 public key must be canonical Base64 for 32 bytes");
        }
        byte[] spki = java.util.Arrays.copyOf(ED25519_SPKI_PREFIX, ED25519_SPKI_PREFIX.length + RAW_KEY_BYTES);
        System.arraycopy(raw, 0, spki, ED25519_SPKI_PREFIX.length, RAW_KEY_BYTES);
        return Base64.getEncoder().encodeToString(spki);
    }

    /**
     * Tells whether some bytes are an Ed25519 SubjectPublicKeyInfo: the exact prefix
     * (algorithm OID 1.3.101.112, no parameters) followed by the 32 key bytes.
     *
     * @param der the decoded bytes
     * @return {@code true} when they are an Ed25519 SPKI-DER key
     */
    public static boolean isSpki(byte[] der) {
        return der != null && der.length == ED25519_SPKI_PREFIX.length + RAW_KEY_BYTES
                && java.util.Arrays.equals(der, 0, ED25519_SPKI_PREFIX.length,
                        ED25519_SPKI_PREFIX, 0, ED25519_SPKI_PREFIX.length);
    }

    /**
     * Extracts the raw 32 key bytes of an Ed25519 SPKI-DER key.
     *
     * @param der the decoded SPKI-DER bytes
     * @return the raw key bytes
     * @throws IllegalArgumentException when the bytes are not an Ed25519 SPKI-DER key
     */
    public static byte[] spkiToRaw(byte[] der) {
        if (!isSpki(der)) {
            throw new IllegalArgumentException("Not an Ed25519 SPKI-DER public key");
        }
        return java.util.Arrays.copyOfRange(der, ED25519_SPKI_PREFIX.length, der.length);
    }
}
