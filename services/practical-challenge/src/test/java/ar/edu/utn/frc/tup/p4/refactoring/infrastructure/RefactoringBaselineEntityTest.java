package ar.edu.utn.frc.tup.p4.refactoring.infrastructure;

import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RefactoringBaselineEntityTest {

    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");

    @Test
    void startsPendingWithoutMetrics() {
        RefactoringBaselineEntity baseline = RefactoringBaselineEntity.pending("c1", "a".repeat(40),
                "b".repeat(40), NOW);

        assertThat(baseline.isPending()).isTrue();
        assertThat(baseline.getId()).isNotNull();
        assertThat(baseline.getRequestedAt()).isEqualTo(NOW);
        assertThat(baseline.metrics()).isNull();
    }

    @Test
    void keepsTheMetricsAndTestsOfAReadyRun() {
        RefactoringBaselineEntity baseline = RefactoringBaselineEntity.pending("c1", "a".repeat(40),
                "b".repeat(40), NOW);
        RefactoringMetrics metrics = new RefactoringMetrics(BigDecimal.valueOf(55), BigDecimal.valueOf(70),
                6, 3, 2, 1);
        baseline.recordExecutionId("exec-1");
        baseline.recordMetrics(metrics);

        baseline.complete(new BaselineOutcome(BaselineStatus.READY, List.of(), List.of("T#a"), metrics, null),
                NOW.plusSeconds(5));

        assertThat(baseline.isReady()).isTrue();
        assertThat(baseline.getSandboxExecutionId()).isEqualTo("exec-1");
        assertThat(baseline.passingTestIds()).containsExactly("T#a");
        assertThat(baseline.metrics()).isEqualTo(metrics);
        assertThat(baseline.getCompletedAt()).isEqualTo(NOW.plusSeconds(5));
    }

    @Test
    void cutsALongReason() {
        RefactoringBaselineEntity baseline = RefactoringBaselineEntity.pending("c1", "a".repeat(40),
                "b".repeat(40), NOW);

        baseline.complete(BaselineOutcome.failed("x".repeat(1500)), NOW);

        assertThat(baseline.getReason()).hasSize(1000);
        assertThat(baseline.getStatus()).isEqualTo(BaselineStatus.FAILED);
    }
}
