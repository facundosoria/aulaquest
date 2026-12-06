package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationPolicy;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class AttemptExpirationPolicyTest {
    private static final LocalDateTime TIMER = LocalDateTime.of(2026, 10, 5, 12, 30);
    private static final LocalDateTime FINAL = LocalDateTime.of(2026, 10, 5, 12, 0);

    @Test
    void effectiveEndPrefersTheEarlierLimit() {
        assertThat(AttemptExpirationPolicy.effectiveEnd(TIMER, FINAL)).isEqualTo(FINAL);
        assertThat(AttemptExpirationPolicy.effectiveEnd(FINAL, TIMER)).isEqualTo(FINAL);
    }

    @Test
    void effectiveEndKeepsTheOnlyPresentLimit() {
        assertThat(AttemptExpirationPolicy.effectiveEnd(TIMER, null)).isEqualTo(TIMER);
        assertThat(AttemptExpirationPolicy.effectiveEnd(null, FINAL)).isEqualTo(FINAL);
        assertThat(AttemptExpirationPolicy.effectiveEnd(null, null)).isNull();
    }

    @Test
    void isLateRequiresStrictlyPassingTheEffectiveEnd() {
        assertThat(AttemptExpirationPolicy.isLate(FINAL.plusSeconds(1), FINAL)).isTrue();
        assertThat(AttemptExpirationPolicy.isLate(FINAL, FINAL)).isFalse();
        assertThat(AttemptExpirationPolicy.isLate(FINAL.minusSeconds(1), FINAL)).isFalse();
        assertThat(AttemptExpirationPolicy.isLate(FINAL.plusSeconds(1), null)).isFalse();
        assertThat(AttemptExpirationPolicy.isLate(null, FINAL)).isFalse();
    }

    @Test
    void finalCloseIsTheFrozenStudentCloseOtherwiseTheVersionDueDate() {
        LocalDateTime due = LocalDateTime.of(2026, 10, 31, 23, 59);
        LocalDateTime studentCloses = LocalDateTime.of(2026, 11, 20, 23, 59);

        assertThat(AttemptExpirationPolicy.finalClose(studentCloses, due)).isEqualTo(studentCloses);
        assertThat(AttemptExpirationPolicy.finalClose(null, due)).isEqualTo(due);
        assertThat(AttemptExpirationPolicy.finalClose(null, null)).isNull();
    }
}
