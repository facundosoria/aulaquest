package ar.edu.utn.frc.tup.p4.engine.rubric;

import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResult;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RepositoryGradingPolicyTest {

    private final RepositoryGradingPolicy policy = new RepositoryGradingPolicy();

    @Test
    void teacherCorrectionTakesPrecedenceEvenWithDisabledAiOrCompilationFailure() {
        assertThat(policy.decide(compilationFailure(), true, false))
                .isEqualTo(RepositoryGradingPolicy.Decision.TEACHER_CORRECTED);
        assertThat(policy.decide(compilationFailure(), true, true))
                .isEqualTo(RepositoryGradingPolicy.Decision.TEACHER_CORRECTED);
        assertThat(policy.decide(null, true, true))
                .isEqualTo(RepositoryGradingPolicy.Decision.TEACHER_CORRECTED);
    }

    @Test
    void disabledAiLeavesAnAiModeAttemptForTeacherReviewWithoutFallback() {
        assertThat(policy.decide(compilationFailure(), false, false))
                .isEqualTo(RepositoryGradingPolicy.Decision.AI_DISABLED);
        assertThat(policy.decide(null, false, false))
                .isEqualTo(RepositoryGradingPolicy.Decision.AI_DISABLED);
    }

    @Test
    void missingSandboxEvidenceCannotReachInferenceOrProduceZero() {
        assertThat(policy.decide(null, false, true)).isEqualTo(RepositoryGradingPolicy.Decision.WAIT_FOR_SANDBOX);
        assertThat(policy.decide(SandboxResult.builder().build(), false, true))
                .isEqualTo(RepositoryGradingPolicy.Decision.WAIT_FOR_SANDBOX);
    }

    @Test
    void confirmedStudentCompilationFailureProducesDeterministicZero() {
        var decision = policy.decide(compilationFailure(), false, true);

        assertThat(decision).isEqualTo(RepositoryGradingPolicy.Decision.COMPILATION_FAILED);
        assertThat(decision.grade()).contains(new BigDecimal("0.00"));
        assertThat(decision.feedback()).contains("The submitted solution did not compile. The final grade is 0.");
        assertThat(decision.feedback().orElseThrow()).doesNotContain("raw compiler diagnostic");
    }

    @Test
    void explicitStudentCompilationReasonIsSufficientWithoutRawRunnerOutput() {
        var result = SandboxResult.builder().ungradedReason(CorrectionReason.STUDENT_NO_COMPILE)
                .ungradedFeedback("Compilation failed.").build();

        assertThat(policy.decide(result, false, true)).isEqualTo(RepositoryGradingPolicy.Decision.COMPILATION_FAILED);
    }

    @ParameterizedTest
    @EnumSource(value = CorrectionReason.class, names = {"ENVIRONMENT_COMPILE_ERROR", "ENVIRONMENT_UNEXPECTED_EXIT"})
    void infrastructureFailuresNeverBecomeStudentCompilationZeros(CorrectionReason reason) {
        var result = SandboxResult.builder().runnerResult(RunnerResult.of("Harness compilation failure", List.of()))
                .ungradedReason(reason).ungradedFeedback("Unavailable infrastructure.").build();

        var decision = policy.decide(result, false, true);

        assertThat(decision).isEqualTo(RepositoryGradingPolicy.Decision.WAIT_FOR_RECOVERY);
        assertThat(decision.grade()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = CorrectionReason.class, names = {"STUDENT_JVM_EXIT", "RETRY_EXHAUSTED"})
    void unsupportedUngradableOutcomesRemainForReview(CorrectionReason reason) {
        var result = SandboxResult.builder().ungradedReason(reason).ungradedFeedback("Review required.").build();

        assertThat(policy.decide(result, false, true)).isEqualTo(RepositoryGradingPolicy.Decision.EXECUTION_REVIEW);
    }

    @Test
    void unexplainedUngradableOutcomeDoesNotAllowInferenceOrGuessStudentBlame() {
        var result = SandboxResult.builder().runnerResult(RunnerResult.of("Compiler failure", List.of()))
                .ungradedFeedback("Unclassified failure.").build();

        assertThat(policy.decide(result, false, true)).isEqualTo(RepositoryGradingPolicy.Decision.EXECUTION_REVIEW);
    }

    @Test
    void failedTestsStillAllowInferenceWhenCompilationSucceeded() {
        var cases = List.of(CaseResult.builder().passed(false).build());
        var result = SandboxResult.builder().runnerResult(RunnerResult.of(null, cases)).testsTotal(1).build();

        assertThat(policy.decide(result, false, true)).isEqualTo(RepositoryGradingPolicy.Decision.INFERENCE_ELIGIBLE);
    }

    @Test
    void compilationSuccessWithoutReportedTestsIsNotMistakenForCompilationFailure() {
        var result = SandboxResult.builder().runnerResult(RunnerResult.of(null, List.of())).build();

        assertThat(policy.decide(result, false, true)).isEqualTo(RepositoryGradingPolicy.Decision.INFERENCE_ELIGIBLE);
    }

    @Test
    void onlyCompilationFailureSuppliesAnAutomaticGradeOrFeedback() {
        for (var decision : RepositoryGradingPolicy.Decision.values()) {
            if (decision != RepositoryGradingPolicy.Decision.COMPILATION_FAILED) {
                assertThat(decision.grade()).isEmpty();
                assertThat(decision.feedback()).isEmpty();
            }
        }
    }

    private static SandboxResult compilationFailure() {
        return SandboxResult.builder().runnerResult(RunnerResult.of("raw compiler diagnostic", List.of())).build();
    }
}
