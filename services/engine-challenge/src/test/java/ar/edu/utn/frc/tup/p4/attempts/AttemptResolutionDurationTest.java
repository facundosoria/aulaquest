package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptResolutionDuration;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidAttemptTimingException;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Covers authoritative submission timing boundaries without persistence or transport. */
class AttemptResolutionDurationTest {
    private static final LocalDateTime START = LocalDateTime.of(2026, 9, 20, 12, 0);
    private final AttemptResolutionDuration duration = new AttemptResolutionDuration();

    @ParameterizedTest
    @CsvSource({"0,0", "999999999,0", "1999999999,1"})
    void acceptsSubmissionAtStartAndTruncatesFractionalSeconds(long elapsedNanos, long expectedSeconds) {
        assertThat(duration.calculate(START, START.plusNanos(elapsedNanos))).isEqualTo(expectedSeconds);
    }

    @Test
    void rejectsSubmissionBeforeStartEvenByOneNanosecond() {
        assertThatThrownBy(() -> duration.calculate(START, START.minusNanos(1)))
                .isInstanceOf(InvalidAttemptTimingException.class);
    }
}
