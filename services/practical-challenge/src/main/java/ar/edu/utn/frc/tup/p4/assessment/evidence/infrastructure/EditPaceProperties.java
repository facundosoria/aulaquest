package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Thresholds of the sudden-completion and typing-pace signals.
 *
 * @param minChars characters one edit must add to count as a sudden completion
 * @param pasteLinkWindow how close an editor paste must be to an edit to explain it
 * @param sessionWarmup start of a session ignored, where the IDE is still loading the template
 * @param maxCharsPerMinute sustained characters per minute above which typing is not plausible
 * @param paceWindow length of the window the pace is measured over
 * @param minPaceEdits fewest edits a window needs to be judged as typing
 */
@ConfigurationProperties(prefix = "app.assessment.evidence.edit-pace")
@SuppressWarnings("PMD.CommentSize")
public record EditPaceProperties(
        @DefaultValue("500") int minChars,
        @DefaultValue("PT5S") Duration pasteLinkWindow,
        @DefaultValue("PT30S") Duration sessionWarmup,
        @DefaultValue("400") int maxCharsPerMinute,
        @DefaultValue("PT60S") Duration paceWindow,
        @DefaultValue("3") int minPaceEdits) {

    /** Smallest accepted count. */
    private static final int FLOOR = 1;

    /** Validates the thresholds at startup. */
    public EditPaceProperties {
        if (minChars < FLOOR || maxCharsPerMinute < FLOOR || minPaceEdits < FLOOR) {
            throw new IllegalArgumentException("app.assessment.evidence.edit-pace counts must be positive");
        }
        if (pasteLinkWindow == null || pasteLinkWindow.isNegative() || sessionWarmup == null
                || sessionWarmup.isNegative() || paceWindow == null || paceWindow.isNegative()
                || paceWindow.isZero()) {
            throw new IllegalArgumentException("app.assessment.evidence.edit-pace durations must be valid");
        }
    }
}
