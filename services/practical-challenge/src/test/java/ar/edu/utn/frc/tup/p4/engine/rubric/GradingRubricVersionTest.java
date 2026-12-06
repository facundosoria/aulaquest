package ar.edu.utn.frc.tup.p4.engine.rubric;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class GradingRubricVersionTest {

    private static final UUID VERSION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final String CHALLENGE_ID = "00000000-0000-4000-8000-000000000002";
    private static final String TEMPLATE_VERSION = "practical-grading-v1";

    @Test
    void carriesExactChallengeAndTemplateIdentityWithoutChangingAnEarlierVersion() {
        var rubric = DefaultGradingRubric.create();
        var first = new GradingRubricVersion(VERSION_ID, CHALLENGE_ID, 1, TEMPLATE_VERSION, rubric);
        var second = new GradingRubricVersion(UUID.randomUUID(), CHALLENGE_ID, 2, "practical-grading-v2", rubric);

        assertThat(first.versionId()).isEqualTo(VERSION_ID);
        assertThat(first.challengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(first.version()).isEqualTo(1);
        assertThat(first.promptTemplateVersion()).isEqualTo(TEMPLATE_VERSION);
        assertThat(first.rubric()).isEqualTo(rubric);
        assertThat(second.version()).isEqualTo(2);
        assertThat(second.versionId()).isNotEqualTo(first.versionId());
    }

    @Test
    void requiresVersionIdentityAndRubric() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new GradingRubricVersion(null, CHALLENGE_ID, 1, TEMPLATE_VERSION, DefaultGradingRubric.create()));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new GradingRubricVersion(VERSION_ID, CHALLENGE_ID, 1, TEMPLATE_VERSION, null));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void requiresPositiveVersion(int version) {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new GradingRubricVersion(VERSION_ID, CHALLENGE_ID, version, TEMPLATE_VERSION, DefaultGradingRubric.create()));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\n\t"})
    void requiresChallengeAndPromptTemplateReferences(String value) {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new GradingRubricVersion(VERSION_ID, value, 1, TEMPLATE_VERSION, DefaultGradingRubric.create()));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new GradingRubricVersion(VERSION_ID, CHALLENGE_ID, 1, value, DefaultGradingRubric.create()));
    }
}
