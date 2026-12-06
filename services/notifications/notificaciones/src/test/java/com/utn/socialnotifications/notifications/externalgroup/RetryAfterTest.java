package com.utn.socialnotifications.notifications.externalgroup;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClientResponseException;

/** How long to wait after a 429, from the Retry-After header or the Telegram body. */
class RetryAfterTest {

    @Test
    void theHeaderWinsAndIsRoundedUpToTheMillisecond() {
        assertThat(RetryAfter.millis(error(header("1.2"), "{\"parameters\":{\"retry_after\":9}}"))).isEqualTo(1200L);
    }

    @Test
    void theBodyIsUsedWhenTheHeaderSaysNothing() {
        assertThat(RetryAfter.millis(error(header(" "), "{\"parameters\":{\"retry_after\":3}}"))).isEqualTo(3000L);
        assertThat(RetryAfter.millis(error(null, "{\"parameters\":{\"retry_after\":0.5}}"))).isEqualTo(500L);
        assertThat(RetryAfter.millis(error(header("soon"), "{\"parameters\":{\"retry_after\":2}}"))).isEqualTo(2000L);
    }

    @Test
    void withoutAUsableHintItWaitsOneSecond() {
        assertThat(RetryAfter.millis(error(null, ""))).isEqualTo(RetryAfter.DEFAULT_MILLIS);
        assertThat(RetryAfter.millis(error(new HttpHeaders(), "not json"))).isEqualTo(RetryAfter.DEFAULT_MILLIS);
        assertThat(RetryAfter.millis(error(null, "{\"parameters\":{\"retry_after\":\"x\"}}")))
                .isEqualTo(RetryAfter.DEFAULT_MILLIS);
        assertThat(RetryAfter.millis(error(header("0"), "{}"))).isEqualTo(RetryAfter.DEFAULT_MILLIS);
    }

    private static HttpHeaders header(final String value) {
        final HttpHeaders headers = new HttpHeaders();
        headers.add("Retry-After", value);
        return headers;
    }

    private static RestClientResponseException error(final HttpHeaders headers, final String body) {
        return new RestClientResponseException("429", 429, "Too Many Requests", headers,
                body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }
}
