package com.utn.socialnotifications.chat.moderation.history;

import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * The selection a backoffice reader asks the moderation history for (HU 3/20 - T01).
 *
 * <p>Every criterion is optional and absent means "do not narrow by this", so the four of them
 * combine freely. The range is half-open, {@code [from, to)}: an incident opened exactly at
 * {@code from} belongs to the selection and one opened exactly at {@code to} does not. That is the
 * only reading of a range that lets a caller walk consecutive days without seeing the same incident
 * on both of them.</p>
 *
 * <p>The inverted range is refused here rather than in the controller because the refusal belongs to
 * the selection itself: a reader that builds this value object by hand deserves the same answer as
 * one that arrives over HTTP.</p>
 *
 * @param organizationId trusted organization to scope the selection to, or null for an internal legacy read.
 * @param courseId course to narrow to, or null for every course.
 * @param userId author of the moderated message to narrow to, or null for every author.
 * @param from inclusive lower bound of the range, or null for no lower bound.
 * @param to exclusive upper bound of the range, or null for no upper bound.
 */
@SuppressWarnings("PMD.CommentSize")
public record ModerationHistoryFilter(UUID organizationId, UUID courseId, UUID userId, Instant from, Instant to) {

    /**
     * Creates a filter without an explicit organization for legacy internal callers.
     *
     * @param legacyCourseId course to narrow to.
     * @param legacyUserId author to narrow to.
     * @param legacyFrom inclusive start.
     * @param legacyTo exclusive end.
     */
    public ModerationHistoryFilter(final UUID legacyCourseId, final UUID legacyUserId,
                                   final Instant legacyFrom, final Instant legacyTo) {
        this(null, legacyCourseId, legacyUserId, legacyFrom, legacyTo);
    }

    /**
     * Refuses a range that ends before it starts.
     */
    public ModerationHistoryFilter {
        if (from != null && to != null && from.isAfter(to)) {
            throw new InvalidChatRequestException("from", NotificationsErrorCode.VALIDATION_INVALID_VALUE,
                    Map.of("to", to.toString()),
                    "Field 'from' must not be after 'to'.");
        }
    }

    /**
     * Tells whether the selection narrows by course.
     *
     * @return true when a course was asked for.
     */
    public boolean hasCourse() {
        return courseId != null;
    }

    /**
     * Tells whether the selection narrows by the author of the moderated message.
     *
     * @return true when an author was asked for.
     */
    public boolean hasUser() {
        return userId != null;
    }

    /**
     * Tells whether the selection carries a lower bound.
     *
     * @return true when the range starts somewhere.
     */
    public boolean hasFrom() {
        return from != null;
    }

    /**
     * Tells whether the selection carries an upper bound.
     *
     * @return true when the range ends somewhere.
     */
    public boolean hasTo() {
        return to != null;
    }
}
