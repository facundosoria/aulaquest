package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.contract.Ed25519PublicKeyEncoding;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.InvalidExchangeRequestException;

import org.springframework.stereotype.Component;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.spec.EdECPoint;
import java.security.spec.EdECPublicKeySpec;
import java.security.spec.NamedParameterSpec;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Reads the Ed25519 device key an app sends when it pairs: the canonical X.509
 * SubjectPublicKeyInfo DER of the shared contract (CON-205) or, transitionally, the
 * raw 32 bytes of RFC 8032 that desktop apps built before that wording still send.
 * Both are normalized to the canonical SPKI-DER base64, which is what is stored, echoed
 * and verified by the Git proxy; the key id hashes the raw bytes, so it is the same for
 * either form. The legacy raw-key conversion also loads stored records that predate the
 * SPKI contract.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public class DeviceKeyParser {

    /** Message of a key that is not canonical base64 or has neither accepted shape. */
    private static final String KEY_SHAPE =
            "devicePublicKey must be canonical Ed25519 SPKI DER or the raw 32 bytes, in base64";

    /** Size of a raw Ed25519 public key. */
    private static final int KEY_BYTES = 32;

    /** DER SubjectPublicKeyInfo prefix for Ed25519 raw keys. */
    private static final byte[] SPKI_PREFIX = HexFormat.of().parseHex("302a300506032b6570032100");

    /** Mask that keeps the low eight bits of a byte read as an int. */
    private static final int BYTE_MASK = 0xff;

    /** Mask of the parity bit of x, in the last byte of the raw key. */
    private static final int PARITY_MASK = 0x80;

    /**
     * Parses a device key.
     * @param base64 canonical SPKI DER bytes, or the raw 32 bytes, in base64
     * @return the key, carrying its canonical SPKI DER base64
     * @throws InvalidExchangeRequestException when it is not canonical base64, has another shape
     *         or is not a usable key
     */
    public DeviceKey parse(String base64) {
        byte[] raw = decodeSpkiOrRaw(base64);
        return parseRaw(raw, Base64.getEncoder().encodeToString(toSpki(raw)));
    }

    /**
     * Reads a raw key from a pre-SPKI stored row during compatibility migration.
     * New HTTP request surfaces must call {@link #parse(String)} instead.
     * @param base64 raw 32 bytes in base64 from a stored row
     * @return the key
     */
    public DeviceKey parseStoredRaw(String base64) {
        return parseRaw(decodeRaw(base64), base64.trim());
    }

    private DeviceKey parseRaw(byte[] raw, String canonicalRepresentation) {
        try {
            PublicKey publicKey = KeyFactory.getInstance("Ed25519").generatePublic(
                    new EdECPublicKeySpec(NamedParameterSpec.ED25519, toPoint(raw)));
            return new DeviceKey(publicKey, canonicalRepresentation, keyId(raw));
        } catch (GeneralSecurityException | IllegalArgumentException invalid) {
            throw new InvalidExchangeRequestException("devicePublicKey is not a valid Ed25519 public key", invalid);
        }
    }

    private static byte[] decodeSpkiOrRaw(String base64) {
        String text = base64.trim();
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(text);
        } catch (IllegalArgumentException notBase64) {
            throw new InvalidExchangeRequestException(KEY_SHAPE, notBase64);
        }
        if (!Base64.getEncoder().encodeToString(decoded).equals(text)) {
            throw new InvalidExchangeRequestException(KEY_SHAPE);
        }
        if (Ed25519PublicKeyEncoding.isSpki(decoded)) {
            return Ed25519PublicKeyEncoding.spkiToRaw(decoded);
        }
        if (decoded.length != KEY_BYTES) {
            throw new InvalidExchangeRequestException(KEY_SHAPE);
        }
        return decoded;
    }

    private static byte[] toSpki(byte[] raw) {
        byte[] spki = java.util.Arrays.copyOf(SPKI_PREFIX, SPKI_PREFIX.length + KEY_BYTES);
        System.arraycopy(raw, 0, spki, SPKI_PREFIX.length, KEY_BYTES);
        return spki;
    }

    private static byte[] decodeRaw(String base64) {
        try {
            byte[] raw = Base64.getDecoder().decode(base64.trim());
            if (raw.length != KEY_BYTES) {
                throw new InvalidExchangeRequestException("Stored device key must be 32 bytes in base64");
            }
            if (!Base64.getEncoder().encodeToString(raw).equals(base64.trim())) {
                throw new InvalidExchangeRequestException("Stored device key must be canonical Base64");
            }
            return raw;
        } catch (IllegalArgumentException notBase64) {
            throw new InvalidExchangeRequestException("Stored device key must be 32 bytes in base64", notBase64);
        }
    }

    private static EdECPoint toPoint(byte[] raw) {
        boolean xOdd = (raw[KEY_BYTES - 1] & PARITY_MASK) != 0;
        BigInteger y = BigInteger.valueOf(raw[KEY_BYTES - 1] & ~PARITY_MASK & BYTE_MASK);
        for (int i = KEY_BYTES - 2; i >= 0; i--) {
            y = y.shiftLeft(Byte.SIZE).or(BigInteger.valueOf(raw[i] & BYTE_MASK));
        }
        return new EdECPoint(xOdd, y);
    }

    private static String keyId(byte[] raw) throws GeneralSecurityException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw));
    }

    /**
     * Decodes a base64 signature sent by the app.
     * @param base64 the signature in base64
     * @return the bytes, or an empty array when the text is not base64 (which no key verifies)
     */
    public byte[] decodeSignature(String base64) {
        try {
            return Base64.getDecoder().decode(base64.trim());
        } catch (IllegalArgumentException notBase64) {
            return new byte[0];
        }
    }
}
