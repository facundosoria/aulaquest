package ar.edu.utn.frc.tup.p4.assessment.similarity.application;

import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.SimilarityLevelProperties;
import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.SimilarityProperties;

import org.springframework.stereotype.Component;

/**
 * How the reads interpret the stored similarity: which algorithm version they show, the one the worker writes with
 * the current settings, and the attention each score asks for, so every client reads the same calibrated
 * thresholds instead of hard-coding its own. A level orders what to open first; it is never a verdict.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class SimilarityReadPolicy {

    /** No similar submission was stored. */
    public static final String NONE = "NONE";

    /** A stored pair below the thresholds: shown, not prioritized. */
    public static final String LOW = "LOW";

    /** Worth a look. */
    public static final String MEDIUM = "MEDIUM";

    /** To open first. */
    public static final String HIGH = "HIGH";

    /** The thresholds. */
    private final SimilarityLevelProperties thresholds;

    /** The version the worker writes with the current settings. */
    private final String version;

    /**
     * Creates the policy.
     * @param levelProperties the thresholds
     * @param similarityProperties the settings of the comparison, which decide its version
     */
    public SimilarityReadPolicy(SimilarityLevelProperties levelProperties, SimilarityProperties similarityProperties) {
        this.thresholds = levelProperties;
        this.version = similarityProperties.algorithmVersion();
    }

    /**
     * The algorithm version whose pairs are shown.
     * @return the version the worker writes with the current settings
     */
    public String algorithmVersion() {
        return version;
    }

    /**
     * The lowest score that asks for a look, the one the course figures count as a similarity alert.
     * @return the MEDIUM threshold
     */
    public double alertThreshold() {
        return thresholds.medium();
    }

    /**
     * The level of a score.
     * @param score the similarity, or null when no pair was stored
     * @return NONE, LOW, MEDIUM or HIGH
     */
    public String levelOf(Double score) {
        if (score == null) {
            return NONE;
        }
        if (score >= thresholds.high()) {
            return HIGH;
        }
        return score >= thresholds.medium() ? MEDIUM : LOW;
    }
}
