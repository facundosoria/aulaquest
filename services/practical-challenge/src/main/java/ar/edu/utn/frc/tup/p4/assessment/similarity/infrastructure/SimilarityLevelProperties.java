package ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Where a similarity score starts asking for attention. Calibrated on winnow-v2 (SimilarityCorpusTest): two
 * independent solutions of one exercise, or a single copied method, stay at about 0.40 or below, because one method
 * written twice the same way and one method copied look alike once names are collapsed; a copy of half a solution
 * scores about 0.70 and a whole copy, renamed or inside a bigger project, 1. MEDIUM therefore starts where more than
 * half of the smaller submission is shared.
 *
 * @param medium lowest score worth a look
 * @param high lowest score that asks to be opened first
 */
@ConfigurationProperties(prefix = "app.assessment.similarity.level")
@SuppressWarnings("PMD.CommentSize")
public record SimilarityLevelProperties(
        @DefaultValue("0.50") double medium,
        @DefaultValue("0.80") double high) {

    /** Validates the thresholds at startup. */
    public SimilarityLevelProperties {
        if (medium <= 0 || high > 1 || medium > high) {
            throw new IllegalArgumentException(
                    "app.assessment.similarity.level needs 0 < medium <= high <= 1");
        }
    }
}
