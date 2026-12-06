package ar.edu.utn.frc.tup.p4.exceptions;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link LlmCreditMarketException}.
 */
class LlmCreditMarketExceptionTest {

    @Test
    @DisplayName("Exception properties are preserved through constructor")
    void constructorPreservesAllProperties() {
        Throwable cause = new RuntimeException("root cause");
        LlmCreditMarketException ex = new LlmCreditMarketException(
                "Custom error message",
                "delivery_blocked",
                409,
                true,
                false,
                "req-test-1",
                cause
        );

        assertThat(ex.getMessage()).isEqualTo("Custom error message");
        assertThat(ex.getCode()).isEqualTo("delivery_blocked");
        assertThat(ex.getHttpStatus()).isEqualTo(409);
        assertThat(ex.isRetryable()).isTrue();
        assertThat(ex.isOutcomeUnknown()).isFalse();
        assertThat(ex.getRequestId()).isEqualTo("req-test-1");
        assertThat(ex.getCause()).isSameAs(cause);
    }

    @Test
    @DisplayName("Convenience constructor without cause or requestId sets defaults")
    void convenienceConstructor() {
        LlmCreditMarketException ex = new LlmCreditMarketException(
                "Timeout",
                "timeout",
                null,
                true,
                true
        );

        assertThat(ex.getMessage()).isEqualTo("Timeout");
        assertThat(ex.getCode()).isEqualTo("timeout");
        assertThat(ex.getHttpStatus()).isNull();
        assertThat(ex.isRetryable()).isTrue();
        assertThat(ex.isOutcomeUnknown()).isTrue();
        assertThat(ex.getRequestId()).isNull();
        assertThat(ex.getCause()).isNull();
    }
}
