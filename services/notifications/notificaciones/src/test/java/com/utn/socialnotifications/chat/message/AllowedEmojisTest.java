package com.utn.socialnotifications.chat.message;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Unit tests for {@link AllowedEmojis}.
 */
@SuppressWarnings("PMD.CommentSize")
class AllowedEmojisTest {

    /** Size of the agreed list. */
    private static final int AGREED_SIZE = 103;

    /** Copy of the agreed list, byte for byte. */
    private static final String AGREED_FILE = "/chat-emoji-whitelist.txt";

    /** Variation selector that makes an emoji render with its emoji presentation. */
    private static final int VARIATION_SELECTOR_16 = 0xFE0F;

    /** Joiner that composes a multi-code-point emoji. */
    private static final int ZERO_WIDTH_JOINER = 0x200D;

    /** @return the agreed list exactly as the product owner handed it over. */
    private static String agreedFile() {
        try (InputStream in = AllowedEmojisTest.class.getResourceAsStream(AGREED_FILE)) {
            return new String(Objects.requireNonNull(in).readAllBytes(), UTF_8).strip();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /** @param codePoints code points to join. @return the text they spell. */
    private static String codePoints(final int... codePoints) {
        final StringBuilder text = new StringBuilder();
        for (final int codePoint : codePoints) {
            text.appendCodePoint(codePoint);
        }
        return text.toString();
    }

    /**
     * Provides every agreed emoji as its own argument.
     *
     * @return one emoji per invocation.
     */
    static Stream<String> agreedEmojis() {
        final String agreed = agreedFile();
        return agreed.codePoints().mapToObj(codePoint -> new String(Character.toChars(codePoint)));
    }

    @Test
    void theListMatchesTheAgreedFileCharacterByCharacter() {
        final String agreed = agreedFile();
        assertEquals(AGREED_SIZE, agreed.codePointCount(0, agreed.length()));
        assertEquals(agreed, AllowedEmojis.list());
    }

    @ParameterizedTest
    @MethodSource("agreedEmojis")
    void everyAgreedEmojiIsAcceptedAloneAndInsideASentence(final String emoji) {
        assertTrue(AllowedEmojis.acceptsAll(emoji), emoji);
        assertTrue(AllowedEmojis.acceptsAll("hola " + emoji + " chau"), emoji);
        assertTrue(AllowedEmojis.acceptsAll(emoji + codePoints(VARIATION_SELECTOR_16)), emoji);
        assertTrue(AllowedEmojis.acceptsAll("hola " + emoji + codePoints(VARIATION_SELECTOR_16) + " chau"), emoji);
    }

    @Test
    void anEmojiOutsideTheListIsRejected() {
        assertFalse(AllowedEmojis.acceptsAll(codePoints(0x1F984)));
        assertFalse(AllowedEmojis.acceptsAll("hola " + codePoints(0x1F984) + " chau"));
        assertFalse(AllowedEmojis.acceptsAll(codePoints(0x1F355)));
    }

    @Test
    void aFlagIsRejected() {
        assertFalse(AllowedEmojis.acceptsAll(codePoints(0x1F1E6, 0x1F1F7)));
    }

    @Test
    void aKeycapIsRejected() {
        assertFalse(AllowedEmojis.acceptsAll(codePoints('1', VARIATION_SELECTOR_16, 0x20E3)));
    }

    @Test
    void aSkinToneIsRejected() {
        assertFalse(AllowedEmojis.acceptsAll(codePoints(0x1F44D, 0x1F3FD)));
    }

    @Test
    void aZwjFamilyIsRejected() {
        assertFalse(AllowedEmojis.acceptsAll(
                codePoints(0x1F468, ZERO_WIDTH_JOINER, 0x1F469, ZERO_WIDTH_JOINER, 0x1F467)));
    }

    @Test
    void aZwjJoinOfTwoListedEmojisIsRejected() {
        assertFalse(AllowedEmojis.acceptsAll(codePoints(0x2764, ZERO_WIDTH_JOINER, 0x1F525)));
        assertFalse(AllowedEmojis.acceptsAll(
                codePoints(0x2764, VARIATION_SELECTOR_16, ZERO_WIDTH_JOINER, 0x1F525)));
    }

    @Test
    void plainTextInAnyScriptIsAccepted() {
        assertTrue(AllowedEmojis.acceptsAll("áéíóúñü ¿Qué tal? ¡Hola!"));
        assertTrue(AllowedEmojis.acceptsAll("日本語"));
        assertTrue(AllowedEmojis.acceptsAll("العربية"));
        assertTrue(AllowedEmojis.acceptsAll("नमस्ते"));
        assertTrue(AllowedEmojis.acceptsAll("© ® ™ → 1 # *"));
        assertTrue(AllowedEmojis.acceptsAll("a".repeat(2000)));
    }

    @Test
    void aZeroWidthJoinerBetweenLettersIsAccepted() {
        assertTrue(AllowedEmojis.acceptsAll(codePoints('a', ZERO_WIDTH_JOINER, 'b')));
    }
}
