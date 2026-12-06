package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Thresholds of the outside-paste signals.
 *
 * @param minChars smallest paste, in characters, that can raise an outside-paste signal
 * @param focusAbsence shortest absence of the app that makes a following paste notable
 * @param focusPasteWindow how long after regaining focus a paste still counts as "right after"
 * @param insertionMinChars smallest insertion without a keyboard paste that raises a large-insertion signal
 * @param cumulativeMinChars smallest outside text, paste or insertion, that adds to the attempt total
 * @param cumulativeChars total outside text of an attempt that raises the cumulative signal
 */
@ConfigurationProperties(prefix = "app.assessment.evidence.clipboard")
@SuppressWarnings("PMD.CommentSize")
public record ClipboardSignalProperties(
        @DefaultValue("500") int minChars,
        @DefaultValue("PT20S") Duration focusAbsence,
        @DefaultValue("PT60S") Duration focusPasteWindow,
        @DefaultValue("500") int insertionMinChars,
        @DefaultValue("100") int cumulativeMinChars,
        @DefaultValue("3000") int cumulativeChars) {

    /** Smallest accepted paste size. */
    private static final int MIN_CHARS_FLOOR = 1;

    /** Validates the thresholds at startup. */
    public ClipboardSignalProperties {
        if (minChars < MIN_CHARS_FLOOR || insertionMinChars < MIN_CHARS_FLOOR
                || cumulativeMinChars < MIN_CHARS_FLOOR || cumulativeChars < MIN_CHARS_FLOOR) {
            throw new IllegalArgumentException("app.assessment.evidence.clipboard sizes must be positive");
        }
        if (focusAbsence == null || focusAbsence.isNegative() || focusPasteWindow == null
                || focusPasteWindow.isNegative() || focusPasteWindow.isZero()) {
            throw new IllegalArgumentException("app.assessment.evidence.clipboard durations must be positive");
        }
    }
}
