package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ProviderRateLimitExceptionTest {

    @Test
    void exposesRetryAfterSeconds() {
        ProviderRateLimitException exception = new ProviderRateLimitException("rate limit exceeded", 30L);

        assertThat(exception.getRetryAfterSeconds()).isEqualTo(30L);
        assertThat(exception).isInstanceOf(WorkspaceException.class);
        assertThat(exception.getMessage()).isEqualTo("rate limit exceeded");
    }
}
