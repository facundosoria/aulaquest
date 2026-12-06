package ar.edu.utn.frc.tup.p4.refactoring.infrastructure;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringPreviewRun;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RefactoringPreviewEntityTest {

    @Test
    void keepsTheDraftMetricsAndState() {
        RefactoringPreviewEntity preview = RefactoringPreviewEntity.pending(RefactoringPreviewRun.builder()
                .challengeId("challenge-1").repositoryUrl("org/repo").courseId("course-1")
                .creatorId("professor-1").language(ProgrammingLanguage.JAVA)
                .templateCommitSha("a".repeat(40)).testsCommitSha("b".repeat(40))
                .build(), "[]", "f".repeat(64), "NAMING,LONG_METHOD,DUPLICATE_LITERAL", Instant.now());
        RefactoringMetrics metrics = new RefactoringMetrics(BigDecimal.valueOf(50), BigDecimal.valueOf(70),
                5, 2, 1, 1);
        preview.recordMetrics(metrics);

        preview.complete(new BaselineOutcome(BaselineStatus.READY, List.of(), List.of("T#a"), metrics, null),
                Instant.now());

        assertThat(preview.getStatus()).isEqualTo(BaselineStatus.READY);
        assertThat(preview.metrics()).isEqualTo(metrics);
        assertThat(preview.getTemplateCommitSha()).isEqualTo("a".repeat(40));
        assertThat(preview.getTestsCommitSha()).isEqualTo("b".repeat(40));
        assertThat(preview.getSourceHash()).isEqualTo("f".repeat(64));
        assertThat(preview.getStyleChecks()).isEqualTo("NAMING,LONG_METHOD,DUPLICATE_LITERAL");
        assertThat(preview.passingTestIds()).containsExactly("T#a");
        assertThat(preview.getSnapshotRepo()).isNull();
        assertThat(preview.getSnapshotSha()).isNull();
    }
}
