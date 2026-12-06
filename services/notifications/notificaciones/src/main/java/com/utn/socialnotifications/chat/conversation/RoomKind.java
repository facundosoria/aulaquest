package com.utn.socialnotifications.chat.conversation;

/**
 * Conversation shape. Retention follows the kind, not the room title.
 */
@SuppressWarnings("PMD.CommentSize")
public enum RoomKind {

    /** Two students of the same course. */
    STUDENT_PAIR,

    /** A student and a teacher of that course. */
    STUDENT_TEACHER,

    /** Teacher, admin or manager with another staff member. Not tied to a course. */
    STAFF,

    /** Admin with a user who is not staff. Not tied to a course. */
    ADMIN_DIRECT,

    /** One room per course, shared by its students and teachers. */
    GROUP,

    /**
     * Two students or professors, one room per pair, bound to no course. It starts as a
     * message request and both may write once the recipient accepts it.
     */
    DIRECT,

    /**
     * A social group of two or more people, bound to no course. Members write freely; there is
     * no course archive that closes it.
     */
    FRIEND_GROUP
}
