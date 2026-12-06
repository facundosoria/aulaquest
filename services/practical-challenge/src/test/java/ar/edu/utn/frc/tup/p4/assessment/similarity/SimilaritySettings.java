package ar.edu.utn.frc.tup.p4.assessment.similarity;

import ar.edu.utn.frc.tup.p4.assessment.similarity.application.SimilarityReadPolicy;
import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.SimilarityLevelProperties;
import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.SimilarityProperties;

import java.time.Duration;

/** The production defaults of the similarity settings, for the tests. */
public final class SimilaritySettings {

    private SimilaritySettings() {
    }

    /**
     * The defaults of {@code app.assessment.similarity.*}.
     * @return the settings
     */
    public static SimilarityProperties defaults() {
        return withTries(true, 5);
    }

    /**
     * The defaults with another switch and number of tries.
     * @param enabled whether the comparison is on
     * @param maxTries tries before a job fails
     * @return the settings
     */
    public static SimilarityProperties withTries(boolean enabled, int maxTries) {
        return new SimilarityProperties(enabled, 12, 8, 48, 30, 10, 4, 0.50, 0.20, 20, 1500, 3,
                Duration.ofMinutes(10), maxTries, Duration.ofMinutes(1));
    }

    /**
     * The read policy with the default thresholds and settings.
     * @return the policy
     */
    public static SimilarityReadPolicy readPolicy() {
        return new SimilarityReadPolicy(new SimilarityLevelProperties(0.50, 0.80), defaults());
    }
}
