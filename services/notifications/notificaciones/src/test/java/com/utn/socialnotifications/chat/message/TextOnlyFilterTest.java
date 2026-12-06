package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.util.StopWatch;

class TextOnlyFilterTest {

    private TextOnlyFilter filter;

    @BeforeEach
    void setUp() {
        filter = new TextOnlyFilter();
    }

    @Test
    void shouldRejectNullContent() {
        Optional<ContentRejection> result = filter.inspect(null);
        assertTrue(result.isPresent());
        assertEquals(ContentRejection.BLANK, result.get());
    }

    @Test
    void shouldRejectBlankContent() {
        Optional<ContentRejection> result = filter.inspect("   ");
        assertTrue(result.isPresent());
        assertEquals(ContentRejection.BLANK, result.get());
    }

    @Test
    void shouldRejectEmptyString() {
        Optional<ContentRejection> result = filter.inspect("");
        assertTrue(result.isPresent());
        assertEquals(ContentRejection.BLANK, result.get());
    }

    @Test
    void shouldAcceptValidText() {
        Optional<ContentRejection> result = filter.inspect("Hello world");
        assertFalse(result.isPresent());
    }

    @Test
    void shouldAcceptTextWithUnicodeAndEmoji() {
        Optional<ContentRejection> result = filter.inspect("Hola mundo \uD83D\uDE00 café ñoño");
        assertFalse(result.isPresent());
    }

    @Test
    void shouldRejectEmojiOutsideTheAgreedList() {
        Optional<ContentRejection> result = filter.inspect("Hola mundo \uD83E\uDD84");
        assertTrue(result.isPresent());
        assertEquals(ContentRejection.UNSUPPORTED_CONTENT, result.get());
    }

    @Test
    void shouldRejectEmojiOutsideTheAgreedListInsideAClosedFence() {
        Optional<ContentRejection> result = filter.inspect("```\nhola \uD83E\uDD84\n```");
        assertTrue(result.isPresent());
        assertEquals(ContentRejection.UNSUPPORTED_CONTENT, result.get());
    }

    @Test
    void shouldAcceptAgreedEmojiInsideAClosedFence() {
        Optional<ContentRejection> result = filter.inspect("```\nhola \uD83D\uDE00\n```");
        assertFalse(result.isPresent());
    }

    @Test
    void shouldRejectAFlag() {
        Optional<ContentRejection> result = filter.inspect("Bandera \uD83C\uDDE6\uD83C\uDDF7");
        assertTrue(result.isPresent());
        assertEquals(ContentRejection.UNSUPPORTED_CONTENT, result.get());
    }

    @Test
    void shouldRejectAKeycap() {
        Optional<ContentRejection> result = filter.inspect("Numero 1\uFE0F\u20E3");
        assertTrue(result.isPresent());
        assertEquals(ContentRejection.UNSUPPORTED_CONTENT, result.get());
    }

    @Test
    void shouldRejectASkinTone() {
        Optional<ContentRejection> result = filter.inspect("Bien \uD83D\uDC4D\uD83C\uDFFD");
        assertTrue(result.isPresent());
        assertEquals(ContentRejection.UNSUPPORTED_CONTENT, result.get());
    }

    @Test
    void shouldRejectAZwjJoinOfTwoAgreedEmojis() {
        Optional<ContentRejection> result = filter.inspect("Fuego \u2764\uFE0F\u200D\uD83D\uDD25");
        assertTrue(result.isPresent());
        assertEquals(ContentRejection.UNSUPPORTED_CONTENT, result.get());
    }

    @Test
    void shouldAcceptMultilineText() {
        Optional<ContentRejection> result = filter.inspect("Line 1\nLine 2\nLine 3");
        assertFalse(result.isPresent());
    }

    @Test
    void shouldAcceptLongWordsUnderThreshold() {
        String longWord = IntStream.range(0, 100).mapToObj(i -> "a").collect(Collectors.joining());
        Optional<ContentRejection> result = filter.inspect("test " + longWord + " end");
        assertFalse(result.isPresent());
    }

    @Test
    void shouldAcceptExactly2000Characters() {
        String unit = "mensaje de texto ";
        String content = unit.repeat(2000 / unit.length());
        content += "x".repeat(2000 - content.length());
        assertEquals(2000, content.length());

        Optional<ContentRejection> result = filter.inspect(content);
        assertFalse(result.isPresent());
    }

    @Test
    void shouldRejectWhenExceeds2000Characters() {
        String content = IntStream.range(0, 2001).mapToObj(i -> "a").collect(Collectors.joining());
        Optional<ContentRejection> result = filter.inspect(content);
        assertTrue(result.isPresent());
        assertEquals(ContentRejection.TOO_LONG, result.get());
    }

    @Test
    void shouldRejectDataUriWithImage() {
        Optional<ContentRejection> result = filter.inspect("data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAE...");
        assertTrue(result.isPresent());
        assertEquals(ContentRejection.UNSUPPORTED_CONTENT, result.get());
    }

    @Test
    void shouldRejectDenseBase64OutsideFence() {
        String denseBase64 = IntStream.range(0, 100).mapToObj(i -> "A").collect(Collectors.joining())
                + "===" + " extra";
        Optional<ContentRejection> result = filter.inspect("Look here: " + denseBase64);
        assertTrue(result.isPresent());
        assertEquals(ContentRejection.UNSUPPORTED_CONTENT, result.get());
    }

    @Test
    void shouldAcceptBase64InsideFencedCodeBlock() {
        String denseBase64 = IntStream.range(0, 150).mapToObj(i -> "A").collect(Collectors.joining());
        String content = "```" + "\n" + denseBase64 + "\n" + "```";
        Optional<ContentRejection> result = filter.inspect(content);
        assertFalse(result.isPresent());
    }

    @Test
    void shouldPerformInspectionUnder5Ms() {
        String worstCase = IntStream.range(0, 2000).mapToObj(i -> "a").collect(Collectors.joining());

        // Warm up
        for (int i = 0; i < 1000; i++) {
            filter.inspect(worstCase);
        }

        StopWatch stopWatch = new StopWatch();
        stopWatch.start();
        filter.inspect(worstCase);
        stopWatch.stop();

        assertTrue(stopWatch.getTotalTimeMillis() < 5, "Inspection took too long: " + stopWatch.getTotalTimeMillis() + "ms");
    }

    @Test
    void shouldAcceptUnclosedFenceWithPlainProse() {
        String content = "```" + "\n" + "Hello world";
        Optional<ContentRejection> result = filter.inspect(content);
        assertFalse(result.isPresent());
    }

    @Test
    void shouldRejectUnclosedFenceWithDenseBase64() {
        String denseBase64 = IntStream.range(0, 150).mapToObj(i -> "A").collect(Collectors.joining());
        String content = "```" + "\n" + denseBase64;
        Optional<ContentRejection> result = filter.inspect(content);
        assertTrue(result.isPresent());
        assertEquals(ContentRejection.UNSUPPORTED_CONTENT, result.get());
    }

    @Test
    void shouldRejectDenseBase64AlphanumericNoPadding() {
        String denseBase64 = IntStream.range(0, 120).mapToObj(i -> "A").collect(Collectors.joining());
        Optional<ContentRejection> result = filter.inspect(denseBase64);
        assertTrue(result.isPresent());
        assertEquals(ContentRejection.UNSUPPORTED_CONTENT, result.get());
    }

    @Test
    void shouldAccept64CharHexHash() {
        String hexHash = IntStream.range(0, 64).mapToObj(i -> "a").collect(Collectors.joining());
        Optional<ContentRejection> result = filter.inspect(hexHash);
        assertFalse(result.isPresent());
    }

    @Test
    void shouldAcceptFenced150CharHash() {
        String hash = IntStream.range(0, 150).mapToObj(i -> "a").collect(Collectors.joining());
        String content = "```" + "\n" + hash + "\n" + "```";
        Optional<ContentRejection> result = filter.inspect(content);
        assertFalse(result.isPresent());
    }

    @Test
    void shouldAcceptDataInputNotImage() {
        Optional<ContentRejection> result = filter.inspect("data:input");
        assertFalse(result.isPresent());
    }

    @Test
    void shouldAcceptDataImageInText() {
        Optional<ContentRejection> result = filter.inspect("see data:image docs");
        assertFalse(result.isPresent());
    }

    @Test
    void shouldRejectDataImagePngBase64() {
        Optional<ContentRejection> result = filter.inspect("data:image/png;base64,AAAA");
        assertTrue(result.isPresent());
        assertEquals(ContentRejection.UNSUPPORTED_CONTENT, result.get());
    }

    @Test
    void shouldAcceptHttpAndHttpsLinksWithLongTokens() {
        String token = "A".repeat(150);
        assertFalse(filter.inspect("https://example.com/resource?token=" + token).isPresent());
        assertFalse(filter.inspect("mira http://example.com/" + token + " y contame").isPresent());
    }
}
