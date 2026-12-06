package ar.edu.utn.frc.tup.p4.progress.model;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;
import org.junit.jupiter.api.Test;

class CountedAttemptRuleTest {

    @Test
    void resolvesNullToBestAsDefault() {
        assertThat(CountedAttemptRule.from(null)).isEqualTo(CountedAttemptRule.BEST);
    }

    @Test
    void resolvesConfiguredCountedAttemptValues() {
        assertThat(CountedAttemptRule.from(CountedAttempt.BEST)).isEqualTo(CountedAttemptRule.BEST);
        assertThat(CountedAttemptRule.from(CountedAttempt.LAST)).isEqualTo(CountedAttemptRule.LAST);
        assertThat(CountedAttemptRule.from(CountedAttempt.FIRST_PASSED)).isEqualTo(CountedAttemptRule.FIRST_PASSED);
    }

    @Test
    void enumIntegrity() {
        assertThat(CountedAttemptRule.values()).containsExactly(
                CountedAttemptRule.BEST,
                CountedAttemptRule.LAST,
                CountedAttemptRule.FIRST_PASSED);
        assertThat(CountedAttemptRule.valueOf("BEST")).isEqualTo(CountedAttemptRule.BEST);
    }
}
