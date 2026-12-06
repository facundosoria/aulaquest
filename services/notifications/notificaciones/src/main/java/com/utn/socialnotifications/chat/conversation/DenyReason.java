package com.utn.socialnotifications.chat.conversation;

/**
 * Why a direct conversation cannot be opened.
 */
public enum DenyReason {

    /** Actor and peer are the same user. */
    SAME_ACTOR,

    /** The pair is not in the course that was offered. */
    NOT_A_MEMBER,

    /** Student pairs are not started once the course is inactive. */
    COURSE_INACTIVE,

    /** The course is archived, so the course-bound room is not opened. */
    COURSE_ARCHIVED,

    /** The roles do not match any conversation the actor may start. */
    NOT_ALLOWED
}
