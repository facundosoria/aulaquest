package ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Startup validation of the similarity settings. */
class SimilarityPropertiesTest {

    private static SimilarityProperties of(int kgram, double minScore, Duration claim, Duration retry) {
        return of(kgram, 30, 0.3, minScore, claim, retry);
    }

    private static SimilarityProperties of(int kgram, int minMatch, double commonShare, double minScore,
            Duration claim, Duration retry) {
        return new SimilarityProperties(true, kgram, 8, 100, minMatch, 10, 4, commonShare, minScore, 20, 1500, 3,
                claim, 5, retry);
    }

    @Test
    void acceptsTheDefaults() {
        SimilarityProperties properties = of(12, 0.20, Duration.ofMinutes(10), Duration.ofMinutes(1));

        assertThat(properties.enabled()).isTrue();
        assertThat(properties.minMatchTokens()).isEqualTo(30);
        assertThat(properties.commonMinStudents()).isEqualTo(4);
        assertThat(properties.commonMinClass()).isEqualTo(10);
        assertThat(properties.commonShare()).isEqualTo(0.3);
    }

    @Test
    void rejectsNonPositiveCountsAScoreOutOfRangeAndBadDurations() {
        assertThatThrownBy(() -> of(0, 0.3, Duration.ofMinutes(1), Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> of(12, 0, Duration.ofMinutes(1), Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> of(12, 1.1, Duration.ofMinutes(1), Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> of(12, 0.3, Duration.ZERO, Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> of(12, 0.3, null, Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> of(12, 0.3, Duration.ofMinutes(1), Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theVersionNamesTheAlgorithmAndChangesWithAnySettingThatDecidesFingerprintsOrPairs() {
        String base = of(12, 0.20, Duration.ofMinutes(10), Duration.ofMinutes(1)).algorithmVersion();

        assertThat(base).startsWith(SimilarityProperties.ALGORITHM + "-").hasSizeLessThanOrEqualTo(32);
        assertThat(of(12, 0.20, Duration.ofMinutes(5), Duration.ofMinutes(2)).algorithmVersion()).isEqualTo(base);
        assertThat(of(13, 0.20, Duration.ofMinutes(10), Duration.ofMinutes(1)).algorithmVersion()).isNotEqualTo(base);
        assertThat(of(12, 31, 0.3, 0.2, Duration.ofMinutes(10), Duration.ofMinutes(1)).algorithmVersion())
                .isNotEqualTo(base);
        assertThat(of(12, 0.25, Duration.ofMinutes(10), Duration.ofMinutes(1)).algorithmVersion()).isNotEqualTo(base);
    }

    @Test
    void rejectsANonPositiveMinimumMatchAndACommonShareOutOfRange() {
        assertThatThrownBy(() -> of(12, 0, 0.3, 0.2, Duration.ofMinutes(1), Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> of(12, 30, 0, 0.2, Duration.ofMinutes(1), Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> of(12, 30, 1.5, 0.2, Duration.ofMinutes(1), Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void defaultMinTokensIsFortyEight() {
        var source = new org.springframework.boot.context.properties.source.MapConfigurationPropertySource(
                java.util.Map.of("app.assessment.similarity.enabled", "true"));

        SimilarityProperties bound = new org.springframework.boot.context.properties.bind.Binder(source)
                .bind("app.assessment.similarity", SimilarityProperties.class).get();

        assertThat(bound.minTokens()).isEqualTo(48);
    }
}
