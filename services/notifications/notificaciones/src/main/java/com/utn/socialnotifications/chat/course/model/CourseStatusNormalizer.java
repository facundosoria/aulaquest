package com.utn.socialnotifications.chat.course.model;

import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Translates any course state an external event carries to the canonical {@link CourseStatus}.
 *
 * <p>The courses domain and the earlier chat stories used several wordings for the same lifecycle
 * (Spanish and English, some of them synonyms). Getting a course wrong from a wording mismatch is a
 * security problem, so an unrecognized or absent value is not guessed: it falls back to
 * {@link CourseStatus#DISABLED}, which grants nothing.</p>
 *
 * <p>The alias table is deliberately a single, explicit place: the exact vocabulary is being pinned
 * down with the courses team (HU3/12, T01), and this is the only code that has to change when it
 * lands.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public final class CourseStatusNormalizer {

    /** Logger, so a vocabulary change on the courses side does not go dark in silence. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CourseStatusNormalizer.class);

    /** Every external spelling, upper-cased, that maps to a canonical state. */
    private static final Map<String, CourseStatus> ALIASES = Map.ofEntries(
            Map.entry("DRAFT", CourseStatus.DRAFT),
            Map.entry("BORRADOR", CourseStatus.DRAFT),
            Map.entry("PLANNED", CourseStatus.DRAFT),
            Map.entry("ACTIVE", CourseStatus.ACTIVE),
            Map.entry("ACTIVO", CourseStatus.ACTIVE),
            Map.entry("ENABLED", CourseStatus.ACTIVE),
            Map.entry("IN_PROGRESS", CourseStatus.ACTIVE),
            Map.entry("STARTED", CourseStatus.ACTIVE),
            Map.entry("ARCHIVED", CourseStatus.ARCHIVED),
            Map.entry("ARCHIVADO", CourseStatus.ARCHIVED),
            Map.entry("FINISHED", CourseStatus.ARCHIVED),
            Map.entry("CLOSED", CourseStatus.ARCHIVED),
            Map.entry("COMPLETED", CourseStatus.ARCHIVED),
            Map.entry("DISABLED", CourseStatus.DISABLED),
            Map.entry("DESACTIVADO", CourseStatus.DISABLED),
            Map.entry("INACTIVE", CourseStatus.DISABLED),
            Map.entry("INACTIVO", CourseStatus.DISABLED),
            Map.entry("SUSPENDED", CourseStatus.DISABLED));

    /**
     * Blocks instantiation: this is a pure translation.
     */
    private CourseStatusNormalizer() {
        // Utility class.
    }

    /**
     * Normalizes one external course state.
     *
     * @param externalState value as it arrived in the event, possibly null, blank or unknown.
     * @return the canonical state, or {@link CourseStatus#DISABLED} when it cannot be recognized.
     */
    public static CourseStatus normalize(final String externalState) {
        if (externalState == null || externalState.isBlank()) {
            LOGGER.debug("Course status is absent; mapping it to DISABLED");
            return CourseStatus.DISABLED;
        }
        final CourseStatus status = ALIASES.get(externalState.trim().toUpperCase(Locale.ROOT));
        if (status == null) {
            LOGGER.warn("Unknown course status '{}'; mapping it to DISABLED", externalState.trim());
            return CourseStatus.DISABLED;
        }
        return status;
    }
}
