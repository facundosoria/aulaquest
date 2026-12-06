package ar.edu.utn.frc.tup.p4.assessment.similarity.application;

import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.SimilarityLevelProperties;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The attention each similarity score asks for, and the validation of its thresholds. */
class SimilarityReadPolicyTest {

    private final SimilarityReadPolicy policy = new SimilarityReadPolicy(new SimilarityLevelProperties(0.4, 0.7),
            ar.edu.utn.frc.tup.p4.assessment.similarity.SimilaritySettings.defaults());

    @Test
    void everyScoreFallsInOneLevelAndTheThresholdsAreInclusive() {
        assertThat(policy.levelOf(null)).isEqualTo(SimilarityReadPolicy.NONE);
        assertThat(policy.levelOf(0.2)).isEqualTo(SimilarityReadPolicy.LOW);
        assertThat(policy.levelOf(0.39)).isEqualTo(SimilarityReadPolicy.LOW);
        assertThat(policy.levelOf(0.4)).isEqualTo(SimilarityReadPolicy.MEDIUM);
        assertThat(policy.levelOf(0.69)).isEqualTo(SimilarityReadPolicy.MEDIUM);
        assertThat(policy.levelOf(0.7)).isEqualTo(SimilarityReadPolicy.HIGH);
        assertThat(policy.levelOf(1.0)).isEqualTo(SimilarityReadPolicy.HIGH);
    }

    @Test
    void theReadsShowTheVersionTheWorkerWritesWithTheCurrentSettings() {
        assertThat(policy.algorithmVersion())
                .isEqualTo(ar.edu.utn.frc.tup.p4.assessment.similarity.SimilaritySettings.defaults().algorithmVersion());
    }

    @Test
    void theThresholdsMustBeOrderedInsideTheScoreRange() {
        assertThat(new SimilarityLevelProperties(0.5, 0.5).high()).isEqualTo(0.5);
        assertThatThrownBy(() -> new SimilarityLevelProperties(0, 0.7)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SimilarityLevelProperties(0.4, 1.1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SimilarityLevelProperties(0.8, 0.7)).isInstanceOf(IllegalArgumentException.class);
    }
}
