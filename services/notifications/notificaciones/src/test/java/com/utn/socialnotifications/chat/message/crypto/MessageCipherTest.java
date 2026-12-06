package com.utn.socialnotifications.chat.message.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import org.junit.jupiter.api.Test;

class MessageCipherTest {

    private static final String OLD = key('a');
    private static final String NEW = key('b');
    private static final String CTX = "chat_message:1:2";

    @Test
    void encryptsAndDecryptsTheSameText() {
        final MessageCipher cipher = new MessageCipher("k1:" + OLD, "k1");

        final String stored = cipher.encrypt("Hola, ¿me pasás el apunte? 🙂", CTX);

        assertThat(stored).startsWith("enc:v1:k1:").doesNotContain("apunte");
        assertThat(cipher.decrypt(stored, CTX)).isEqualTo("Hola, ¿me pasás el apunte? 🙂");
    }

    @Test
    void theSameTextNeverLooksTheSameTwice() {
        final MessageCipher cipher = new MessageCipher("k1:" + OLD, "k1");

        assertThat(cipher.encrypt("hola", CTX)).isNotEqualTo(cipher.encrypt("hola", CTX));
    }

    @Test
    void aTamperedValueIsRejected() {
        final MessageCipher cipher = new MessageCipher("k1:" + OLD, "k1");
        final String stored = cipher.encrypt("hola", CTX);
        final int payloadStart = stored.lastIndexOf(':') + 1;
        final byte[] payload = Base64.getDecoder().decode(stored.substring(payloadStart));
        payload[payload.length / 2] ^= 0x01;
        final String tampered = stored.substring(0, payloadStart) + Base64.getEncoder().encodeToString(payload);

        assertThatThrownBy(() -> cipher.decrypt(tampered, CTX)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aValueCopiedIntoAnotherMessageDoesNotDecrypt() {
        final MessageCipher cipher = new MessageCipher("k1:" + OLD, "k1");
        final String stored = cipher.encrypt("hola", CTX);

        assertThatThrownBy(() -> cipher.decrypt(stored, "chat_message:3:2")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void textStoredBeforeEncryptionIsReadAsItIs() {
        final MessageCipher cipher = new MessageCipher("k1:" + OLD, "k1");

        assertThat(cipher.decrypt("mensaje viejo", CTX)).isEqualTo("mensaje viejo");
        assertThat(cipher.decrypt(null, CTX)).isNull();
        assertThat(cipher.encrypt(null, CTX)).isNull();
    }

    @Test
    void afterARotationTheOldKeyStillReadsAndTheNewOneWrites() {
        final String written = new MessageCipher("k1:" + OLD, "k1").encrypt("antes de rotar", CTX);
        final MessageCipher rotated = new MessageCipher("k1:" + OLD + ",k2:" + NEW, "k2");

        assertThat(rotated.decrypt(written, CTX)).isEqualTo("antes de rotar");
        assertThat(rotated.isCurrent(written)).isFalse();
        assertThat(rotated.isCurrent(rotated.encrypt("después", CTX))).isTrue();
        assertThat(rotated.encrypt("después", CTX)).startsWith("enc:v1:k2:");
    }

    @Test
    void aValueOfAKeyThatIsNoLongerConfiguredFailsLoudly() {
        final String written = new MessageCipher("k1:" + OLD, "k1").encrypt("hola", CTX);
        final MessageCipher other = new MessageCipher("k2:" + NEW, "k2");

        assertThatThrownBy(() -> other.decrypt(written, CTX)).hasMessageContaining("k1");
    }

    @Test
    void theServiceDoesNotStartWithoutAUsableActiveKey() {
        assertThatThrownBy(() -> new MessageCipher("", "")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new MessageCipher("k1:" + OLD, "k2")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new MessageCipher("k1:" + Base64.getEncoder().encodeToString(new byte[16]), "k1"))
                .hasMessageContaining("32 bytes");
        assertThatThrownBy(() -> new MessageCipher("k%1:" + OLD, "k%1")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new MessageCipher("k1:no-es-base64!", "k1")).isInstanceOf(IllegalStateException.class);
    }

    private static String key(final char fill) {
        return Base64.getEncoder().encodeToString(String.valueOf(fill).repeat(32).getBytes());
    }
}
