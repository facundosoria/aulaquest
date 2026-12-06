package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Thresholds of the signals that compare the attempts of one challenge and course.
 *
 * @param minPasteChars smallest paste whose text hash is compared between students; a short snippet is
 *        pasted by many people and proves nothing
 * @param maxOtherAttempts most other attempts a flag lists; the detail still carries the full count
 */
@ConfigurationProperties(prefix = "app.assessment.evidence.shared")
@SuppressWarnings("PMD.CommentSize")
public record SharedSignalProperties(
        @DefaultValue("200") int minPasteChars,
        @DefaultValue("20") int maxOtherAttempts) {

    /** Smallest accepted count. */
    private static final int FLOOR = 1;

    /** Validates the thresholds at startup. */
    public SharedSignalProperties {
        if (minPasteChars < FLOOR || maxOtherAttempts < FLOOR) {
            throw new IllegalArgumentException("app.assessment.evidence.shared counts must be positive");
        }
    }
}
