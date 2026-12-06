package com.utn.socialnotifications.chat.message.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class MessageContentEncryptionTest {

    private final MessageCipher cipher = new MessageCipher(
            "k1:" + Base64.getEncoder().encodeToString("a".repeat(32).getBytes()), "k1");
    private SimpleMeterRegistry meters;
    private MessageContentEncryption listener;

    @BeforeEach
    void setUp() {
        meters = new SimpleMeterRegistry();
        listener = new MessageContentEncryption(cipher, meters);
    }

    @Test
    void theStoredValueIsBoundToTheMessage() {
        final ChatMessage message = message("Mi DNI es 40.123.456");

        listener.seal(message);

        assertThat(message.getStoredContent()).startsWith("enc:v1:k1:").doesNotContain("40.123.456");
        assertThat(cipher.decrypt(message.getStoredContent(),
                MessageContentEncryption.contextOf(message.getId(), message.getChannelId())))
                .isEqualTo("Mi DNI es 40.123.456");
    }

    @Test
    void aTextLongerThanTheSendPathAllowsIsRefusedBeforeTheInsert() {
        assertThatThrownBy(() -> listener.seal(message("a".repeat(2001)))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aValueThatDoesNotDecryptReadsAsUnavailableWithoutBreakingTheLoad() {
        final ChatMessage original = message("hola");
        listener.seal(original);
        final ChatMessage other = message("otra cosa");
        other.sealContent(original.getStoredContent());

        listener.open(other);

        assertThat(other.getContent()).isEqualTo(MessageContentEncryption.UNAVAILABLE);
        assertThat(meters.counter("chat.encryption.decrypt.failures").count()).isEqualTo(1.0);
    }

    @Test
    void changingTheTextOfAStoredMessageIsRefused() {
        final ChatMessage message = message("hola");
        listener.seal(message);
        listener.keepImmutable(message);

        ReflectionTestUtils.setField(message, "content", "editado");

        assertThatThrownBy(() -> listener.keepImmutable(message)).hasMessageContaining("immutable");
    }

    private static ChatMessage message(final String text) {
        return ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(UUID.randomUUID())
                .author(UUID.randomUUID(), com.utn.socialnotifications.chat.model.AuthorRole.STUDENT)
                .content(text)
                .moderationStatus(ModerationStatus.ALLOWED)
                .createdAt(Instant.now())
                .build();
    }
}
