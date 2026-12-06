package com.utn.socialnotifications.chat.model;

import com.utn.socialnotifications.chat.conversation.RoomKind;

/**
 * Type of a chat channel, as the epic's canon defines it. One channel table holds them all.
 *
 * <p>The conversation policy works with a finer vocabulary ({@link RoomKind}) because it has to
 * tell a staff conversation from an admin one to decide whether it may be opened at all. Once the
 * channel exists both are the same thing — two people, no course — so they land on
 * {@link #SUPPORT}.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public enum ChannelType {

    /** Group channel of a course. The only type bound to a course. */
    COURSE_GROUP,

    /** Two students of the same course. */
    STUDENT_DIRECT,

    /** A student and a teacher. */
    TEACHER_DIRECT,

    /** Staff with staff, or an admin with any user. Not bound to a course. */
    SUPPORT,

    /** The global direct room of two people, whatever courses they share. */
    DIRECT,

    /** A social group of friends, bound to no course. */
    FRIEND_GROUP;

    /**
     * Maps the policy's room kind to the persisted channel type.
     *
     * @param kind kind decided by the conversation policy.
     * @return matching channel type.
     */
    public static ChannelType from(final RoomKind kind) {
        return switch (kind) {
            case GROUP -> COURSE_GROUP;
            case STUDENT_PAIR -> STUDENT_DIRECT;
            case STUDENT_TEACHER -> TEACHER_DIRECT;
            case STAFF, ADMIN_DIRECT -> SUPPORT;
            case DIRECT -> DIRECT;
            case FRIEND_GROUP -> FRIEND_GROUP;
        };
    }

}
