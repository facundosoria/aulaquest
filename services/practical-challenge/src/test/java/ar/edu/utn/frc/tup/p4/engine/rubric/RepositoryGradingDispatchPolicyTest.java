package ar.edu.utn.frc.tup.p4.engine.rubric;

import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResult;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingDispatchPolicy.Action.COMPILATION_ZERO;
import static ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingDispatchPolicy.Action.INTERNAL_EVALUATION;
import static ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingDispatchPolicy.Action.PREPARE_INFERENCE;
import static ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingDispatchPolicy.Action.TEACHER_CORRECTED;
import static ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingDispatchPolicy.Action.TEACHER_REVIEW;
import static ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingDispatchPolicy.Action.WAIT_FOR_PERMISSION;
import static ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingDispatchPolicy.Action.WAIT_FOR_RECOVERY;
import static ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingDispatchPolicy.Action.WAIT_FOR_SANDBOX;
import static ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelectionPolicy.AiPermission.DISABLED;
import static ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelectionPolicy.AiPermission.ENABLED;
import static ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelectionPolicy.AiPermission.UNAVAILABLE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RepositoryGradingDispatchPolicyTest {

    private final RepositoryGradingDispatchPolicy policy = new RepositoryGradingDispatchPolicy();
    private final RepositoryGradingSelection llm = new RepositoryGradingSelection("attempt", "challenge",
            RepositoryGradingSelection.Mode.LLM, new GradingRubricVersion(UUID.randomUUID(), "challenge", 1,
            DefaultGradingRubric.PROMPT_TEMPLATE_VERSION, DefaultGradingRubric.create()));
    private final RepositoryGradingSelection internal = new RepositoryGradingSelection("attempt", "challenge",
            RepositoryGradingSelection.Mode.INTERNAL, null);

    @ParameterizedTest
    @EnumSource(RepositoryGradingSelectionPolicy.AiPermission.class)
    void teacherCorrectionStopsBothEvaluatorsBeforeAnyPermissionOrExecutionDecision(
            RepositoryGradingSelectionPolicy.AiPermission permission) {
        assertThat(policy.decide(llm, compilationFailure(), true, permission)).isEqualTo(TEACHER_CORRECTED);
        assertThat(policy.decide(internal, null, true, permission)).isEqualTo(TEACHER_CORRECTED);
    }

    @ParameterizedTest
    @EnumSource(RepositoryGradingSelectionPolicy.AiPermission.class)
    void internalAttemptNeverSwitchesToLlmWhenAiPermissionChanges(RepositoryGradingSelectionPolicy.AiPermission permission) {
        assertThat(policy.decide(internal, null, false, permission)).isEqualTo(INTERNAL_EVALUATION);
    }

    @Test
    void disabledAiLeavesAnAlreadyLlmAttemptForTeacherReviewInsteadOfInternalGradingOrZero() {
        assertThat(policy.decide(llm, compilationFailure(), false, DISABLED)).isEqualTo(TEACHER_REVIEW);
        assertThat(policy.decide(llm, null, false, DISABLED)).isEqualTo(TEACHER_REVIEW);
        assertThat(llm.mode()).isEqualTo(RepositoryGradingSelection.Mode.LLM);
    }

    @Test
    void unknownPermissionWaitsWithoutInferenceStudentZeroOrModeChange() {
        assertThat(policy.decide(llm, compilationFailure(), false, UNAVAILABLE)).isEqualTo(WAIT_FOR_PERMISSION);
        assertThat(policy.decide(llm, null, false, null)).isEqualTo(WAIT_FOR_PERMISSION);
        assertThat(policy.decide(llm, null, true, null)).isEqualTo(TEACHER_CORRECTED);
    }

    @Test
    void confirmedCompilationFailureIsTheOnlyAutomaticZeroAction() {
        assertThat(policy.decide(llm, compilationFailure(), false, ENABLED)).isEqualTo(COMPILATION_ZERO);
        var explicit = SandboxResult.builder().ungradedReason(CorrectionReason.STUDENT_NO_COMPILE).build();
        assertThat(policy.decide(llm, explicit, false, ENABLED)).isEqualTo(COMPILATION_ZERO);
    }

    @ParameterizedTest
    @EnumSource(value = CorrectionReason.class, names = {"ENVIRONMENT_COMPILE_ERROR", "ENVIRONMENT_UNEXPECTED_EXIT"})
    void infrastructureFailureCannotProduceAStudentZeroEvenWithCompilerDiagnostics(CorrectionReason reason) {
        var sandbox = SandboxResult.builder().runnerResult(RunnerResult.of("Compiler diagnostics", List.of()))
                .ungradedReason(reason).build();

        assertThat(policy.decide(llm, sandbox, false, ENABLED)).isEqualTo(WAIT_FOR_RECOVERY);
    }

    @Test
    void missingExecutionEvidenceWaitsRatherThanInvokingInference() {
        assertThat(policy.decide(llm, null, false, ENABLED)).isEqualTo(WAIT_FOR_SANDBOX);
        assertThat(policy.decide(llm, SandboxResult.builder().build(), false, ENABLED)).isEqualTo(WAIT_FOR_SANDBOX);
    }

    @Test
    void failedTestsDoNotPreventInferenceIfCompilationSucceeded() {
        var sandbox = SandboxResult.builder().runnerResult(RunnerResult.of(null,
                List.of(CaseResult.builder().passed(false).build()))).testsTotal(1).build();

        assertThat(policy.decide(llm, sandbox, false, ENABLED)).isEqualTo(PREPARE_INFERENCE);
    }

    @Test
    void successfulCompilationWithoutTestCasesAlsoRemainsEligible() {
        var sandbox = SandboxResult.builder().runnerResult(RunnerResult.of(null, List.of())).build();

        assertThat(policy.decide(llm, sandbox, false, ENABLED)).isEqualTo(PREPARE_INFERENCE);
    }

    @Test
    void unsupportedExecutionFailureRequiresReviewWithoutFallback() {
        var sandbox = SandboxResult.builder().ungradedReason(CorrectionReason.STUDENT_JVM_EXIT).build();

        assertThat(policy.decide(llm, sandbox, false, ENABLED)).isEqualTo(TEACHER_REVIEW);
    }

    @Test
    void noRecordedSelectionIsNotAnImplicitLlmAttempt() {
        assertThatThrownBy(() -> policy.decide(null, null, false, ENABLED)).isInstanceOf(IllegalArgumentException.class);
    }

    private static SandboxResult compilationFailure() {
        return SandboxResult.builder().runnerResult(RunnerResult.of("Compilation failed", List.of())).build();
    }
}
