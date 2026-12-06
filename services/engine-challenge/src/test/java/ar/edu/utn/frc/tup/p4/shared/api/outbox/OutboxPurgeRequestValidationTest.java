package ar.edu.utn.frc.tup.p4.shared.api.outbox;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests validating constraints for {@link OutboxPurgeRequest}.
 */
class OutboxPurgeRequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    @DisplayName("OutboxPurgeRequest allows null parameters (system defaults applied later)")
    void allowsNullParameters() {
        OutboxPurgeRequest empty = new OutboxPurgeRequest(null, null);
        assertThat(validator.validate(empty)).isEmpty();
    }

    @Test
    @DisplayName("OutboxPurgeRequest allows valid retention and batch bounds")
    void allowsValidBounds() {
        OutboxPurgeRequest validMin = new OutboxPurgeRequest(0, 1);
        assertThat(validator.validate(validMin)).isEmpty();

        OutboxPurgeRequest validMax = new OutboxPurgeRequest(
                OutboxPurgeRequest.MAX_RETENTION_DAYS,
                1000);
        assertThat(validator.validate(validMax)).isEmpty();
    }

    @Test
    @DisplayName("OutboxPurgeRequest rejects out-of-bounds retention or batches")
    void rejectsOutOfBoundsValues() {
        OutboxPurgeRequest negativeRetention = new OutboxPurgeRequest(-1, 10);
        assertThat(validator.validate(negativeRetention)).hasSize(1);

        OutboxPurgeRequest excessiveRetention = new OutboxPurgeRequest(OutboxPurgeRequest.MAX_RETENTION_DAYS + 1, 10);
        assertThat(validator.validate(excessiveRetention)).hasSize(1);

        OutboxPurgeRequest zeroBatches = new OutboxPurgeRequest(14, 0);
        assertThat(validator.validate(zeroBatches)).hasSize(1);

        OutboxPurgeRequest excessiveBatches = new OutboxPurgeRequest(14, 1001);
        assertThat(validator.validate(excessiveBatches)).hasSize(1);
    }
}
