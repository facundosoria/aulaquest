package com.utn.socialnotifications.chat.message.crypto;

import com.utn.socialnotifications.chat.message.TextOnlyFilter;
import com.utn.socialnotifications.chat.model.ChatMessage;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Encrypts a chat message's text when it is inserted and decrypts it when it is loaded, so the rest
 * of the code works with the text and the table only holds ciphertext.
 *
 * <p>The ciphertext is bound to the message: its id and channel are the authenticated data, so a
 * value copied from one row into another does not decrypt. The text is also capped here, at the same
 * length the send path enforces, since the column can no longer do it.</p>
 *
 * <p>A row that cannot be decrypted (tampered with, or written with a key that is no longer
 * configured) does not break the query that loaded it: its text reads {@value #UNAVAILABLE}, the
 * failure is logged with the message id and counted in {@code chat.encryption.decrypt.failures}.</p>
 *
 * <p>Hibernate gets this listener from Spring, so the keys come from the configuration.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class MessageContentEncryption {

    /** Text shown for a message whose stored value cannot be decrypted. */
    public static final String UNAVAILABLE = "[mensaje no disponible]";

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(MessageContentEncryption.class);

    /** Cipher. */
    private final MessageCipher cipher;

    /** Messages that could not be decrypted. */
    private final Counter failures;

    /**
     * Creates the listener.
     *
     * @param messageCipher cipher.
     * @param meters metric registry.
     */
    public MessageContentEncryption(final MessageCipher messageCipher, final MeterRegistry meters) {
        this.cipher = messageCipher;
        this.failures = meters != null
                ? Counter.builder("chat.encryption.decrypt.failures").register(meters)
                : null;
    }

    /**
     * Spring constructor: resolves optional dependencies when running in sliced test slices like DataJpaTest.
     *
     * @param messageCipher optional cipher.
     * @param meters optional metric registry.
     */
    @Autowired
    public MessageContentEncryption(final Optional<MessageCipher> messageCipher,
                                    final Optional<MeterRegistry> meters) {
        this(messageCipher.orElse(null), meters.orElse(null));
    }

    /**
     * Context a message's ciphertext is bound to.
     *
     * @param messageId message identifier.
     * @param channelId channel identifier.
     * @return the authenticated data.
     */
    public static String contextOf(final UUID messageId, final UUID channelId) {
        return "chat_message:" + messageId + ":" + channelId;
    }

    /**
     * Encrypts the text before the insert.
     *
     * @param message message about to be stored.
     * @throws IllegalStateException when the text is longer than the send path allows.
     */
    @PrePersist
    public void seal(final ChatMessage message) {
        final String text = message.getContent();
        if (text != null && text.length() > TextOnlyFilter.MAX_LENGTH) {
            throw new IllegalStateException("A chat message cannot be longer than " + TextOnlyFilter.MAX_LENGTH
                    + " characters");
        }
        if (cipher != null) {
            message.sealContent(cipher.encrypt(text, contextOf(message.getId(), message.getChannelId())));
        }
    }

    /**
     * Decrypts the text after a load. A value that cannot be decrypted reads {@value #UNAVAILABLE}.
     *
     * @param message message just loaded.
     */
    @PostLoad
    public void open(final ChatMessage message) {
        if (cipher == null) {
            return;
        }
        try {
            message.openContent(cipher.decrypt(message.getStoredContent(),
                    contextOf(message.getId(), message.getChannelId())));
        } catch (IllegalStateException ex) {
            if (failures != null) {
                failures.increment();
            }
            LOGGER.error("Chat message {} could not be decrypted; it reads as unavailable", message.getId(), ex);
            message.openContent(UNAVAILABLE);
        }
    }

    /**
     * Refuses to change what was said, like the database does.
     *
     * @param message message about to be updated.
     * @throws IllegalStateException when its text was changed.
     */
    @PreUpdate
    public void keepImmutable(final ChatMessage message) {
        if (message.isContentChanged()) {
            throw new IllegalStateException("chat_message " + message.getId() + " is immutable: its text cannot change");
        }
    }
}
