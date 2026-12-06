package ar.edu.utn.frc.tup.p4.engine.rubric.feedback;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReviewCalibrationPolicyTest {

    @Test
    void theFirstCorrectionsOfARubricAreAlwaysReviewed() {
        var policy = new ReviewCalibrationPolicy(20, 10);

        for (int reviewed = 0; reviewed < 20; reviewed++) {
            assertThat(policy.requiresReview(UUID.randomUUID(), reviewed)).as("reviewed=%d", reviewed).isTrue();
        }
    }

    @Test
    void afterCalibrationOnlyADeterministicSampleIsReviewed() {
        var policy = new ReviewCalibrationPolicy(20, 10);
        var sampled = 0;
        var total = 1000;
        for (int index = 0; index < total; index++) {
            var id = UUID.randomUUID();
            if (policy.requiresReview(id, 20)) {
                sampled++;
                assertThat(policy.requiresReview(id, 20)).isTrue();
            }
        }
        assertThat(sampled).isBetween(1, total / 5);
    }

    @Test
    void anInvalidCountIsRejectedInsteadOfGuessing() {
        var policy = new ReviewCalibrationPolicy(20, 10);

        assertThatThrownBy(() -> policy.requiresReview(null, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> policy.requiresReview(UUID.randomUUID(), -1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReviewCalibrationPolicy(-1, 10)).isInstanceOf(IllegalArgumentException.class);
    }
}
