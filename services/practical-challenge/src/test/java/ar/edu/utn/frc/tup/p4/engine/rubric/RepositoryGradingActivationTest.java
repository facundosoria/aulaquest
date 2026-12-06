package ar.edu.utn.frc.tup.p4.engine.rubric;

import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelectionPolicy.AiPermission;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RepositoryGradingActivationTest {

    private final RepositoryGradingActivation activation = new RepositoryGradingActivation();

    @Test
    void aPinnedInternalAttemptNeverRequiresAiConditions() {
        assertThat(activation.decide(GradingEvaluator.INTERNAL, false, AiPermission.UNAVAILABLE))
                .isEqualTo(RepositoryGradingActivation.Decision.INTERNAL_EVALUATION);
        assertThat(activation.decide(GradingEvaluator.INTERNAL, true, AiPermission.ENABLED))
                .isEqualTo(RepositoryGradingActivation.Decision.INTERNAL_EVALUATION);
    }

    @Test
    void llmRequiresTheThreeIndependentConditionsAndNeverFallsBack() {
        assertThat(activation.decide(GradingEvaluator.LLM, true, AiPermission.ENABLED))
                .isEqualTo(RepositoryGradingActivation.Decision.READY_FOR_INFERENCE);
        assertThat(activation.decide(GradingEvaluator.LLM, false, AiPermission.ENABLED))
                .isEqualTo(RepositoryGradingActivation.Decision.TEACHER_REVIEW);
        assertThat(activation.decide(GradingEvaluator.LLM, true, AiPermission.DISABLED))
                .isEqualTo(RepositoryGradingActivation.Decision.TEACHER_REVIEW);
    }

    @Test
    void unknownPermissionWaitsInsteadOfBeingReadAsDisabledOrEnabled() {
        assertThat(activation.decide(GradingEvaluator.LLM, true, AiPermission.UNAVAILABLE))
                .isEqualTo(RepositoryGradingActivation.Decision.WAIT_FOR_PERMISSION);
        assertThat(activation.decide(GradingEvaluator.LLM, true, null))
                .isEqualTo(RepositoryGradingActivation.Decision.WAIT_FOR_PERMISSION);
        assertThat(activation.decide(GradingEvaluator.LLM, false, AiPermission.UNAVAILABLE))
                .isEqualTo(RepositoryGradingActivation.Decision.WAIT_FOR_PERMISSION);
    }

    @Test
    void anAbsentPinnedEvaluatorIsAProgrammingErrorRatherThanAnImplicitChoice() {
        assertThatThrownBy(() -> activation.decide(null, true, AiPermission.ENABLED))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
