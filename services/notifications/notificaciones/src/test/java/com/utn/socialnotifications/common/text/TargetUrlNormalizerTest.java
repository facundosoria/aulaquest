package com.utn.socialnotifications.common.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.utn.socialnotifications.notifications.model.UserNotification;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;

class TargetUrlNormalizerTest {

    static Stream<String> validUrls() {
        return Stream.of(
                "/desafios/12",
                "/cursos/3/ranking?tab=semana&x=1",
                "https://ejemplo.com/a?b=1&c=2");
    }

    static Stream<String> rejectedUrls() {
        return Stream.of(
                "javascript:alert(1)",
                "JaVaScRiPt:alert(1)",
                "  javascript:alert(1)",
                "data:text/html,<script>",
                "vbscript:x",
                "//evil.com",
                "/\\evil.com",
                "<script>alert(1)</script>");
    }

    @ParameterizedTest
    @MethodSource("validUrls")
    void keepsASafeUrlUnchanged(final String url) {
        assertEquals(url, TargetUrlNormalizer.normalize(url));
    }

    @ParameterizedTest
    @MethodSource("rejectedUrls")
    void dropsAnUnsafeUrl(final String url) {
        assertNull(TargetUrlNormalizer.normalize(url));
    }

    @ParameterizedTest
    @NullAndEmptySource
    void dropsNullAndEmpty(final String url) {
        assertNull(TargetUrlNormalizer.normalize(url));
    }

    @Test
    void dropsABlankValue() {
        assertNull(TargetUrlNormalizer.normalize("   "));
    }

    @Test
    void keepsAUrlThatIsExactlyTheColumnLength() {
        String url = "/" + "a".repeat(UserNotification.TARGET_URL_LENGTH - 1);

        assertEquals(UserNotification.TARGET_URL_LENGTH, url.length());
        assertEquals(url, TargetUrlNormalizer.normalize(url));
    }

    @Test
    void dropsAUrlLongerThanTheColumn() {
        String url = "/" + "a".repeat(UserNotification.TARGET_URL_LENGTH);

        assertEquals(UserNotification.TARGET_URL_LENGTH + 1, url.length());
        assertNull(TargetUrlNormalizer.normalize(url));
    }
}
