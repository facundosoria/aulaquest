package ar.edu.utn.frc.tup.p4.support;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.EdECPublicKey;
import java.security.spec.EdECPoint;
import java.util.Base64;
import java.util.HexFormat;

/**
 * A real Ed25519 device key pair, the way the desktop app would hold it: the public
 * half is sent as the raw 32 bytes of RFC 8032 in base64, and the private half signs.
 */
public final class DeviceKeyFixture {

    private static final int KEY_BYTES = 32;

    private final KeyPair pair;

    public DeviceKeyFixture() {
        try {
            this.pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Gives the public key the app sends when it pairs.
     * @return the raw 32 bytes in base64
     */
    public String publicKeyBase64() {
        return Base64.getEncoder().encodeToString(raw());
    }

    /**
     * Gives the public key in the SPKI-DER envelope of the shared contract (CON-205).
     * @return the X.509 SubjectPublicKeyInfo in base64
     */
    public String spkiPublicKeyBase64() {
        return Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
    }

    /**
     * Gives the identifier the server derives from the public key.
     * @return lowercase hex SHA-256 of the raw key
     */
    public String keyId() {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw()));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Signs a text with the private key.
     * @param message the text, signed as UTF-8
     * @return the 64 byte signature in base64
     */
    public String sign(String message) {
        return signRaw(message.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Signs raw bytes with the private key, the way the batch contract signs the 32-byte digest.
     * @param message the bytes to sign
     * @return the 64 byte signature in base64
     */
    public String signRaw(byte[] message) {
        try {
            Signature signature = Signature.getInstance("Ed25519");
            signature.initSign(pair.getPrivate());
            signature.update(message);
            return Base64.getEncoder().encodeToString(signature.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Signs the raw bytes of a hex encoded digest, the way CON-202 batches are signed.
     * @param hexDigest lowercase hex digest
     * @return the 64 byte signature in base64
     */
    public String signDigest(String hexDigest) {
        try {
            Signature signature = Signature.getInstance("Ed25519");
            signature.initSign(pair.getPrivate());
            signature.update(HexFormat.of().parseHex(hexDigest));
            return Base64.getEncoder().encodeToString(signature.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private byte[] raw() {
        EdECPoint point = ((EdECPublicKey) pair.getPublic()).getPoint();
        byte[] bigEndian = point.getY().toByteArray();
        byte[] raw = new byte[KEY_BYTES];
        for (int i = 0; i < bigEndian.length && i < KEY_BYTES; i++) {
            raw[i] = bigEndian[bigEndian.length - 1 - i];
        }
        if (point.isXOdd()) {
            raw[KEY_BYTES - 1] |= (byte) 0x80;
        }
        return raw;
    }
}
