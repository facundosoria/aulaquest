package ar.edu.utn.frc.tup.p4.engine.rubric;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection.Mode.INTERNAL;
import static ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection.Mode.LLM;
import static ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelectionPolicy.AiPermission.DISABLED;
import static ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelectionPolicy.AiPermission.ENABLED;
import static ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelectionPolicy.AiPermission.UNAVAILABLE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RepositoryGradingSelectionPolicyTest {

    private final RepositoryGradingSelectionPolicy policy = new RepositoryGradingSelectionPolicy();
    private final GradingRubricVersion rubric = new GradingRubricVersion(UUID.randomUUID(), "challenge", 1,
            DefaultGradingRubric.PROMPT_TEMPLATE_VERSION, DefaultGradingRubric.create());

    @ParameterizedTest
    @EnumSource(RepositoryGradingSelectionPolicy.AiPermission.class)
    void explicitInternalSelectionNeverActivatesAiBecauseARubricExists(RepositoryGradingSelectionPolicy.AiPermission permission) {
        var result = select(INTERNAL, permission, rubric);

        assertThat(result.mode()).isEqualTo(INTERNAL);
        assertThat(result.rubric()).isNull();
    }

    @Test
    void llmSelectionCapturesTheExactOwnedSnapshot() {
        var result = select(LLM, ENABLED, rubric);

        assertThat(result.attemptId()).isEqualTo("attempt");
        assertThat(result.challengeId()).isEqualTo("challenge");
        assertThat(result.mode()).isEqualTo(LLM);
        assertThat(result.rubric()).isSameAs(rubric);
    }

    @Test
    void aCourseWithoutAiUsesInternalGradingAtCreation() {
        assertThat(select(LLM, DISABLED, null).mode()).isEqualTo(INTERNAL);
    }

    @Test
    void unavailablePermissionNeverSilentlySelectsEitherEvaluator() {
        assertThatThrownBy(() -> select(LLM, UNAVAILABLE, rubric)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> select(LLM, null, rubric)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void missingOrForeignRubricCannotBecomeAnLlmSelection() {
        assertThatThrownBy(() -> select(LLM, ENABLED, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> policy.select("attempt", "other", ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                LLM, ENABLED, rubric)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void neitherMissingModeNorMissingChallengeTypeIsInferredFromContent() {
        assertThatThrownBy(() -> select(null, ENABLED, rubric)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> policy.select("attempt", "challenge", null, LLM, ENABLED, rubric))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @EnumSource(ChallengeType.class)
    void selectionAcceptsOnlyRepositoryProgrammingTypes(ChallengeType type) {
        if (type.isInline() || type == ChallengeType.SOKOBAN_CODE_GATES
                || type == ChallengeType.ARCHITECTURE_AND_MICROSERVICES_MODELING) {
            assertThatThrownBy(() -> policy.select("attempt", "challenge", type, LLM, ENABLED, rubric))
                    .isInstanceOf(IllegalArgumentException.class);
        } else {
            var mode = policy.select("attempt", "challenge", type, LLM, ENABLED, rubric).mode();
            assertThat(mode).isEqualTo(LLM);
        }
    }

    @Test
    void refactoringCanSelectTheLlmEvaluatorLikeAnyOtherRepositoryChallenge() {
        var selection = policy.select("attempt", "challenge", ChallengeType.REFACTORING, LLM, ENABLED, rubric);

        assertThat(selection.mode()).isEqualTo(LLM);
        assertThat(selection.rubric()).isSameAs(rubric);
    }

    @Test
    void selectionValueRejectsIncompleteIdentitiesAndMixedEvaluatorState() {
        assertThatThrownBy(() -> new RepositoryGradingSelection(" ", "challenge", INTERNAL, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RepositoryGradingSelection("attempt", null, INTERNAL, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RepositoryGradingSelection("attempt", "challenge", null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RepositoryGradingSelection("attempt", "challenge", INTERNAL, rubric))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private RepositoryGradingSelection select(RepositoryGradingSelection.Mode mode,
            RepositoryGradingSelectionPolicy.AiPermission permission, GradingRubricVersion version) {
        return policy.select("attempt", "challenge", ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, mode, permission, version);
    }
}
