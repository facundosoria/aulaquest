package ar.edu.utn.frc.tup.p4.bugfix.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BugFixBaselineEntityTest {

    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");

    @Test
    void startsPendingWithoutTests() {
        BugFixBaselineEntity baseline = BugFixBaselineEntity.pending("c1", "a".repeat(40), "b".repeat(40), NOW);

        assertThat(baseline.isPending()).isTrue();
        assertThat(baseline.getId()).isNotNull();
        assertThat(baseline.getRequestedAt()).isEqualTo(NOW);
        assertThat(baseline.failingTestIds()).isEmpty();
        assertThat(baseline.passingTestIds()).isEmpty();
    }

    @Test
    void keepsTheTestsOfACompletedRun() {
        BugFixBaselineEntity baseline = BugFixBaselineEntity.pending("c1", "a".repeat(40), null, NOW);
        baseline.recordExecutionId("exec-1");

        baseline.complete(new BaselineOutcome(BaselineStatus.READY, List.of("T#a", "T#b"), List.of("T#c"), null),
                NOW.plusSeconds(5));

        assertThat(baseline.isPending()).isFalse();
        assertThat(baseline.getSandboxExecutionId()).isEqualTo("exec-1");
        assertThat(baseline.failingTestIds()).containsExactly("T#a", "T#b");
        assertThat(baseline.passingTestIds()).containsExactly("T#c");
        assertThat(baseline.getCompletedAt()).isEqualTo(NOW.plusSeconds(5));
    }

    @Test
    void cutsALongReason() {
        BugFixBaselineEntity baseline = BugFixBaselineEntity.pending("c1", "a".repeat(40), null, NOW);

        baseline.complete(BaselineOutcome.failed("x".repeat(1500)), NOW);

        assertThat(baseline.getReason()).hasSize(1000);
        assertThat(baseline.getStatus()).isEqualTo(BaselineStatus.FAILED);
    }
}
