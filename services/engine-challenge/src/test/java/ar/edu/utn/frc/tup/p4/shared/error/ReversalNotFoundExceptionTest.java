package ar.edu.utn.frc.tup.p4.shared.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Unit tests verifying ReversalNotFoundException creation and status codes.
 */
class ReversalNotFoundExceptionTest {

    @Test
    @DisplayName("Creates exception with REVERSAL_NOT_FOUND code and 404 NOT_FOUND status")
    void createsExceptionWithErrorCodeAndNotFoundStatus() {
        UUID attemptId = UUID.randomUUID();
        ReversalNotFoundException exception = new ReversalNotFoundException(attemptId);

        assertThat(exception.getCode()).isEqualTo("REVERSAL_NOT_FOUND");
        assertThat(exception.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(exception.getMessage()).contains("No reversal found for attempt " + attemptId);
        assertThat(exception).isInstanceOf(AttemptBusinessException.class);
    }

    @Test
    @DisplayName("Preserves attemptId in exception message detail")
    void preservesAttemptIdInDetailMessage() {
        UUID attemptId = UUID.fromString("11111111-2222-3333-4444-555555555555");
        ReversalNotFoundException exception = new ReversalNotFoundException(attemptId);

        assertThat(exception.getMessage())
                .isEqualTo("No reversal found for attempt 11111111-2222-3333-4444-555555555555");
    }
}
