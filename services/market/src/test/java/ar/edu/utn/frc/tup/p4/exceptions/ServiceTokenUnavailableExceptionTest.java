package ar.edu.utn.frc.tup.p4.exceptions;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ServiceTokenUnavailableExceptionTest {

    @Test
    @DisplayName("Message-only constructor keeps the message and has no cause")
    void keepsTheMessage() {
        ServiceTokenUnavailableException exception = new ServiceTokenUnavailableException("no token");

        assertThat(exception).isInstanceOf(RuntimeException.class).hasMessage("no token").hasNoCause();
    }

    @Test
    @DisplayName("Message-and-cause constructor keeps both")
    void keepsMessageAndCause() {
        IllegalStateException cause = new IllegalStateException("boom");

        ServiceTokenUnavailableException exception = new ServiceTokenUnavailableException("no token", cause);

        assertThat(exception).hasMessage("no token").hasCause(cause);
    }
}
