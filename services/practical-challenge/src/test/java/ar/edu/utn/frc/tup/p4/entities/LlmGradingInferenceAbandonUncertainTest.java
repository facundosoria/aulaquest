package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LlmGradingInferenceAbandonUncertainTest {
    private static final Instant CREATED = Instant.parse("2026-11-04T10:00:00Z");
    private static final Instant NOW = CREATED.plusSeconds(700);

    private static LlmGradingInferenceEntity row(GradingInferenceState state, UUID planOperation) {
        var row = new LlmGradingInferenceEntity();
        ReflectionTestUtils.setField(row, "createdAt", CREATED);
        ReflectionTestUtils.setField(row, "state", state);
        ReflectionTestUtils.setField(row, "planOperationId", planOperation);
        ReflectionTestUtils.setField(row, "attemptNo", 1);
        return row;
    }

    @Test
    void abandonUncertainOnlyMovesAnUncertainPlanOperation() {
        for (var state : new GradingInferenceState[] {GradingInferenceState.UNKNOWN,
                GradingInferenceState.DISPATCHING}) {
            var row = row(state, UUID.randomUUID());

            row.abandonUncertain(NOW);

            assertThat(row.getState()).isEqualTo(GradingInferenceState.REJECTED);
            assertThat(row.getOutcomeCode()).isEqualTo("OUTCOME_UNKNOWN");
            assertThat(row.getUpdatedAt()).isEqualTo(NOW);
        }
        for (var state : new GradingInferenceState[] {GradingInferenceState.PREPARED,
                GradingInferenceState.NOT_DISPATCHED, GradingInferenceState.COMPLETED,
                GradingInferenceState.REJECTED, GradingInferenceState.CANCELLED}) {
            var settled = row(state, UUID.randomUUID());
            assertThatThrownBy(() -> settled.abandonUncertain(NOW)).isInstanceOf(IllegalStateException.class);
            assertThat(settled.getState()).isEqualTo(state);
        }
        var legacy = row(GradingInferenceState.UNKNOWN, null);
        assertThatThrownBy(() -> legacy.abandonUncertain(NOW)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anAbandonedAttemptCanBePreparedForANewIdentity() {
        var row = row(GradingInferenceState.UNKNOWN, UUID.randomUUID());
        row.recordAiWait(null, null);

        row.abandonUncertain(NOW);
        row.resetForRetry(NOW, NOW.plusSeconds(30));

        assertThat(row.getState()).isEqualTo(GradingInferenceState.PREPARED);
        assertThat(row.getAttemptNo()).isEqualTo(2);
        assertThat(row.currentAttemptStartedAt()).isEqualTo(NOW);
    }
}
