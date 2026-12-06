package com.utn.socialnotifications.chat.conversation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Stable identity of a direct pair and of the single group room of a course.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ConversationKeys {

    /** Separates the parts of a key. */
    private static final String SEPARATOR = "|";

    /** Course part used when the room is not bound to a course. */
    private static final String NO_COURSE = "-";

    /**
     * Utility class.
     */
    private ConversationKeys() {
        // Keys only.
    }

    /**
     * Key of a direct room. The two user ids are ordered, so either side finds the same row.
     *
     * @param kind room kind.
     * @param courseId course identifier. Null for staff and admin rooms.
     * @param firstId one member.
     * @param secondId the other member.
     * @return pair key.
     */
    public static String direct(final RoomKind kind, final UUID courseId,
                                final UUID firstId, final UUID secondId) {
        List<UUID> ordered = new ArrayList<>();
        ordered.add(firstId);
        ordered.add(secondId);
        ordered.sort(Comparator.naturalOrder());
        String coursePart = courseId == null ? NO_COURSE : courseId.toString();
        return kind.name() + SEPARATOR + coursePart + SEPARATOR + ordered.get(0) + SEPARATOR + ordered.get(1);
    }

    /**
     * Key of the group room of a course.
     *
     * @param courseId course identifier.
     * @return group key.
     */
    public static String group(final UUID courseId) {
        return RoomKind.GROUP.name() + SEPARATOR + courseId;
    }
}
