package ar.edu.utn.frc.tup.p4.attempts.model;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import org.junit.jupiter.api.Test;

/** Unit tests for the LlmComplexity functional rich enum. */
class LlmComplexityTest {

    @Test
    void parsesComplexityStringsCaseInsensitively() {
        assertThat(LlmComplexity.fromString("low")).isEqualTo(LlmComplexity.LOW);
        assertThat(LlmComplexity.fromString("LOW")).isEqualTo(LlmComplexity.LOW);
        assertThat(LlmComplexity.fromString("medium")).isEqualTo(LlmComplexity.MEDIUM);
        assertThat(LlmComplexity.fromString("Medium")).isEqualTo(LlmComplexity.MEDIUM);
        assertThat(LlmComplexity.fromString("high")).isEqualTo(LlmComplexity.HIGH);
        assertThat(LlmComplexity.fromString("HIGH")).isEqualTo(LlmComplexity.HIGH);

        assertThat(LlmComplexity.fromString("invalid")).isNull();
        assertThat(LlmComplexity.fromString("   ")).isNull();
        assertThat(LlmComplexity.fromString(null)).isNull();
    }

    @Test
    void infersComplexityFromDifficultyAsStub() {
        assertThat(LlmComplexity.fromDifficulty(ChallengeDifficulty.BASIC)).isEqualTo(LlmComplexity.LOW);
        assertThat(LlmComplexity.fromDifficulty(ChallengeDifficulty.MEDIUM)).isEqualTo(LlmComplexity.MEDIUM);
        assertThat(LlmComplexity.fromDifficulty(ChallengeDifficulty.ADVANCED)).isEqualTo(LlmComplexity.HIGH);
        assertThat(LlmComplexity.fromDifficulty(null)).isEqualTo(LlmComplexity.MEDIUM);
    }

    @Test
    void resolvesExternalComplexityWithFallback() {
        assertThat(LlmComplexity.resolve("high", ChallengeDifficulty.BASIC)).isEqualTo(LlmComplexity.HIGH);
        assertThat(LlmComplexity.resolve("LOW", ChallengeDifficulty.ADVANCED)).isEqualTo(LlmComplexity.LOW);
        assertThat(LlmComplexity.resolve(null, ChallengeDifficulty.ADVANCED)).isEqualTo(LlmComplexity.HIGH);
        assertThat(LlmComplexity.resolve("", ChallengeDifficulty.BASIC)).isEqualTo(LlmComplexity.LOW);
        assertThat(LlmComplexity.resolve("unknown", ChallengeDifficulty.MEDIUM)).isEqualTo(LlmComplexity.MEDIUM);
    }

    @Test
    void resolvesConfiguredComplexityBeforeReportedAndDifficulty() {
        assertThat(LlmComplexity.resolve("HIGH", "low", ChallengeDifficulty.BASIC)).isEqualTo(LlmComplexity.HIGH);
        assertThat(LlmComplexity.resolve(null, "high", ChallengeDifficulty.BASIC)).isEqualTo(LlmComplexity.HIGH);
        assertThat(LlmComplexity.resolve("unknown", "low", ChallengeDifficulty.ADVANCED))
                .isEqualTo(LlmComplexity.LOW);
        assertThat(LlmComplexity.resolve("", "  ", ChallengeDifficulty.ADVANCED)).isEqualTo(LlmComplexity.HIGH);
        assertThat(LlmComplexity.resolve(null, null, null)).isEqualTo(LlmComplexity.MEDIUM);
    }

    @Test
    void keysMatchCourseParameters() {
        assertThat(LlmComplexity.LOW.key()).isEqualTo(CourseParameters.COMPLEXITY_LOW);
        assertThat(LlmComplexity.MEDIUM.key()).isEqualTo(CourseParameters.COMPLEXITY_MEDIUM);
        assertThat(LlmComplexity.HIGH.key()).isEqualTo(CourseParameters.COMPLEXITY_HIGH);
    }
}
