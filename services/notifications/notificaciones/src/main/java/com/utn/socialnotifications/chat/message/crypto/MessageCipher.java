package com.utn.socialnotifications.chat.message.crypto;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Encrypts the text of chat messages at rest with AES-256-GCM.
 *
 * <p>The stored value is {@code enc:v1:{keyId}:{base64(nonce | ciphertext | tag)}}. The key id
 * travels with every value, so a key can be rotated: new text is written with the active key and
 * every configured key keeps reading what it wrote. The keys come from the environment of each
 * deployment ({@code CHAT_ENCRYPTION_KEYS}, {@code CHAT_ENCRYPTION_ACTIVE_KEY}) and never from the
 * database; without an active key the service does not start.</p>
 *
 * <p>Every value is bound to its context with GCM's additional authenticated data (the message id
 * and channel): a ciphertext copied into another row does not decrypt.</p>
 *
 * <p>A value without the prefix is text stored before encryption existed and is returned as it is,
 * until the backfill rewrites it.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class MessageCipher {

    /** Prefix of every encrypted value, version included. */
    public static final String PREFIX = "enc:v1:";

    /** Separator between the key id and the payload. */
    private static final char KEY_SEPARATOR = ':';

    /** Separator between configured keys. */
    private static final String KEYS_SEPARATOR = ",";

    /** Transformation: AES in GCM mode, which authenticates as well as encrypts. */
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    /** Key algorithm. */
    private static final String ALGORITHM = "AES";

    /** Key length AES-256 requires, in bytes. */
    private static final int KEY_BYTES = 32;

    /** Nonce length GCM recommends, in bytes. */
    private static final int NONCE_BYTES = 12;

    /** Authentication tag length, in bits. */
    private static final int TAG_BITS = 128;

    /** Allowed key ids: they end up in stored values and in a LIKE prefix, so no wildcard may slip in. */
    private static final Pattern KEY_ID = Pattern.compile("[A-Za-z0-9-]{1,32}");

    /** Source of the nonces. */
    private static final SecureRandom RANDOM = new SecureRandom();

    /** Every configured key, by id. */
    private final Map<String, SecretKey> keys;

    /** Key new text is written with. */
    private final String activeKeyId;

    /**
     * Creates the cipher from the deployment's configuration.
     *
     * @param configuredKeys {@code id:base64} pairs separated by commas; each key is 32 bytes.
     * @param activeKey id of the key new text is written with.
     * @throws IllegalStateException when a key is malformed or the active one is missing.
     */
    public MessageCipher(@Value("${app.chat.encryption.keys:}") final String configuredKeys,
                         @Value("${app.chat.encryption.active-key:}") final String activeKey) {
        this.keys = parse(configuredKeys);
        this.activeKeyId = activeKey == null ? "" : activeKey.trim();
        if (!keys.containsKey(activeKeyId)) {
            throw new IllegalStateException("Chat encryption needs CHAT_ENCRYPTION_ACTIVE_KEY to name one of "
                    + "CHAT_ENCRYPTION_KEYS; got '" + activeKeyId + "' and " + keys.keySet());
        }
    }

    /**
     * Encrypts a text with the active key, bound to its context.
     *
     * @param plaintext text to protect, possibly {@code null}.
     * @param context what the value belongs to (authenticated, not encrypted).
     * @return the stored value, or {@code null} for {@code null}.
     */
    public String encrypt(final String plaintext, final String context) {
        if (plaintext == null) {
            return null;
        }
        final byte[] nonce = new byte[NONCE_BYTES];
        RANDOM.nextBytes(nonce);
        try {
            final Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, keys.get(activeKeyId), new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            final byte[] sealed = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            final byte[] payload = ByteBuffer.allocate(nonce.length + sealed.length).put(nonce).put(sealed).array();
            return PREFIX + activeKeyId + KEY_SEPARATOR + Base64.getEncoder().encodeToString(payload);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Could not encrypt a chat message", ex);
        }
    }

    /**
     * Decrypts a stored value. Text stored before encryption is returned as it is.
     *
     * @param stored stored value, possibly {@code null}.
     * @param context what the value belongs to; it must be the one it was encrypted with.
     * @return the text, or {@code null} for {@code null}.
     * @throws IllegalStateException when the key is unknown, the value was tampered with or it
     *         belongs to another context.
     */
    public String decrypt(final String stored, final String context) {
        if (stored == null || !isEncrypted(stored)) {
            return stored;
        }
        final int separator = stored.indexOf(KEY_SEPARATOR, PREFIX.length());
        if (separator < 0) {
            throw new IllegalStateException("Malformed encrypted chat message");
        }
        final String keyId = stored.substring(PREFIX.length(), separator);
        final SecretKey key = keys.get(keyId);
        if (key == null) {
            throw new IllegalStateException("No key '" + keyId + "' to decrypt a chat message");
        }
        try {
            final byte[] payload = Base64.getDecoder().decode(stored.substring(separator + 1));
            final Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, payload, 0, NONCE_BYTES));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            final byte[] plain = cipher.doFinal(payload, NONCE_BYTES, payload.length - NONCE_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("Could not decrypt a chat message with key '" + keyId + "'", ex);
        }
    }

    /**
     * Whether a stored value is encrypted at all.
     *
     * @param stored stored value.
     * @return true when it carries the prefix.
     */
    public static boolean isEncrypted(final String stored) {
        return stored != null && stored.startsWith(PREFIX);
    }

    /**
     * Whether a stored value is already written with the active key, so the backfill can skip it.
     *
     * @param stored stored value.
     * @return true when no rewrite is needed.
     */
    public boolean isCurrent(final String stored) {
        return stored != null && stored.startsWith(activePrefix());
    }

    /**
     * Prefix of the values written with the active key.
     *
     * @return {@code enc:v1:{activeKeyId}:}.
     */
    public String activePrefix() {
        return PREFIX + activeKeyId + KEY_SEPARATOR;
    }

    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops") // One key object per configured key.
    private static Map<String, SecretKey> parse(final String configured) {
        final Map<String, SecretKey> parsed = new LinkedHashMap<>();
        if (configured == null || configured.isBlank()) {
            return parsed;
        }
        for (final String entry : configured.split(KEYS_SEPARATOR)) {
            final String trimmed = entry.trim();
            final int separator = trimmed.indexOf(KEY_SEPARATOR);
            if (separator <= 0) {
                throw new IllegalStateException("CHAT_ENCRYPTION_KEYS entries must be id:base64");
            }
            final String id = trimmed.substring(0, separator);
            if (!KEY_ID.matcher(id).matches()) {
                throw new IllegalStateException("Chat encryption key ids may only hold letters, digits and '-'");
            }
            final byte[] material;
            try {
                material = Base64.getDecoder().decode(trimmed.substring(separator + 1));
            } catch (IllegalArgumentException ex) {
                throw new IllegalStateException("Chat encryption key '" + id + "' is not valid base64", ex);
            }
            if (material.length != KEY_BYTES) {
                throw new IllegalStateException("Chat encryption key '" + id + "' must be 32 bytes (AES-256)");
            }
            parsed.put(id, new SecretKeySpec(material, ALGORITHM));
        }
        return Map.copyOf(parsed);
    }
}
