package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.engine.aggregation.QualityAggregator;
import ar.edu.utn.frc.tup.p4.engine.dimension.ComplexityEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.CorrectnessEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.EvaluationContext;
import ar.edu.utn.frc.tup.p4.engine.dimension.PerformanceEvaluator;
import ar.edu.utn.frc.tup.p4.engine.dimension.StyleEvaluator;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Proposed .NET results use the existing normalized Sandbox contract, not raw TRX or JUnit XML. */
class CSharpResultContractTest {

    private static final String EXECUTION = "550e8400-e29b-41d4-a716-446655440000";
    private final SandboxResultAdapter adapter = new SandboxResultAdapter();

    private static SandboxGradingJobPayload answer(String status) {
        boolean passed = "PASSED".equals(status);
        return SandboxGradingJobPayload.builder().executionId(EXECUTION).status("COMPLETED")
                .compilation(new SandboxGradingJobPayload.CompilationPayload("OK"))
                .score(new SandboxGradingJobPayload.ScorePayload(passed ? BigDecimal.valueOf(100) : BigDecimal.ZERO,
                        BigDecimal.valueOf(100)))
                .tests(List.of(SandboxGradingJobPayload.TestPayload.builder().suite("addition")
                        .className("Exercise.Hidden.AdditionTests").methodName("AddsTwoPositiveOperands")
                        .status(status).build())).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"PASSED", "FAILED"})
    void normalizedCsharpCasesProduceAValidGradeWithoutJavaAnalysis(String status) {
        var result = adapter.toResultGradingJob(EXECUTION, answer(status));
        assertThat(result.isGraded()).isTrue();
        var profile = EvaluationProfile.builder().language(ProgrammingLanguage.CSHARP)
                .correctnessThreshold(BigDecimal.valueOf(50))
                .weight(DimensionType.CORRECTNESS, BigDecimal.valueOf(40))
                .weight(DimensionType.COMPLEXITY, BigDecimal.valueOf(30))
                .weight(DimensionType.STYLE, BigDecimal.valueOf(30)).build();
        var context = EvaluationContext.builder().runnerResult(result.getRunnerResult()).build();
        var complexity = new ComplexityEvaluator().evaluate(context);
        var style = new StyleEvaluator().evaluate(context);
        assertThat(complexity.getState()).isEqualTo(DimensionState.NOT_APPLICABLE);
        assertThat(style.getState()).isEqualTo(DimensionState.NOT_APPLICABLE);
        assertThat(new PerformanceEvaluator().evaluate(context).getState()).isEqualTo(DimensionState.NOT_APPLICABLE);
        var grade = new QualityAggregator().aggregate(List.of(new CorrectnessEvaluator().evaluate(context),
                complexity, style), profile);
        assertThat(grade.getQuality()).isEqualByComparingTo("PASSED".equals(status) ? "100" : "0");
    }

    @Test
    void absentTestsAndInfrastructureFailureNeverBecomeApproval() {
        var empty = answer("PASSED");
        empty.setTests(List.of());
        assertThat(adapter.toResultGradingJob(EXECUTION, empty).isGraded()).isFalse();
        empty.setStatus("INTERNAL_ERROR");
        assertThat(adapter.toResultGradingJob(EXECUTION, empty).isGraded()).isFalse();
        assertThatThrownBy(() -> adapter.toResultGradingJob("different-execution", answer("PASSED")))
                .isInstanceOf(InvalidSandboxResultException.class);
    }

    @Test
    void compilationFailureIsStudentEvidenceInsteadOfInfrastructureFailure() {
        var failed = answer("FAILED");
        failed.setCompilation(new SandboxGradingJobPayload.CompilationPayload("FAILED"));
        failed.setTests(List.of());
        failed.setScore(null);
        var result = adapter.toResultGradingJob(EXECUTION, failed);
        assertThat(result.isGraded()).isTrue();
        assertThat(result.getRunnerResult().hasCompilationError()).isTrue();
    }
}
