package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class LlmGradingInferenceAttemptClockTest {
    private static final Instant CREATED = Instant.parse("2026-11-04T10:00:00Z");

    private static LlmGradingInferenceEntity rejectedRow() {
        var row = new LlmGradingInferenceEntity();
        ReflectionTestUtils.setField(row, "createdAt", CREATED);
        ReflectionTestUtils.setField(row, "state", GradingInferenceState.REJECTED);
        return row;
    }

    @Test
    void theFirstAttemptIsMeasuredFromTheReservation() {
        assertThat(rejectedRow().currentAttemptStartedAt()).isEqualTo(CREATED);
    }

    @Test
    void aRetryScheduledLongAfterTheReservationRestartsTheWindowOfTheNewAttempt() {
        var row = rejectedRow();
        Instant retryAt = CREATED.plus(Duration.ofMinutes(45));

        row.resetForRetry(retryAt, retryAt.plusSeconds(30));

        assertThat(row.currentAttemptStartedAt()).isEqualTo(retryAt);
        assertThat(row.getCreatedAt()).isEqualTo(CREATED);
        assertThat(row.getAttemptNo()).isEqualTo(2);
    }

    @Test
    void theRepairNoteSurvivesTheResetSoTheNextAttemptCanSendIt() {
        var row = rejectedRow();
        row.recordRepairNote("/summary: violates minLength 10");

        row.resetForRetry(CREATED.plusSeconds(60), CREATED.plusSeconds(90));

        assertThat(row.getRepairNote()).isEqualTo("/summary: violates minLength 10");
    }

    @Test
    void aLaterOutcomeWithoutViolationsReplacesTheNoteInsteadOfLeavingAStaleOne() {
        var row = rejectedRow();
        row.recordRepairNote("/summary: violates minLength 10");

        row.recordRepairNote(null);
        assertThat(row.getRepairNote()).isNull();

        row.recordRepairNote("/summary: violates minLength 10");
        row.recordRepairNote("  ");
        assertThat(row.getRepairNote()).isNull();
    }
}
