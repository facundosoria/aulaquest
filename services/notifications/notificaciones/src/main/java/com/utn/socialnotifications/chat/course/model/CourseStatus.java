package com.utn.socialnotifications.chat.course.model;

/**
 * Canonical state of a course in the chat module, normalized from every vocabulary the courses
 * domain publishes.
 *
 * <p>The stories of the chat epic used four different wordings for the same lifecycle, so the
 * projection stores only these four and the rest of the module reads only these
 * (HU3/12, T05, business rule BR-01).</p>
 *
 * @see CourseStatusNormalizer
 */
@SuppressWarnings("PMD.CommentSize")
public enum CourseStatus {

    /** Created but not running yet. Its group channel is hidden from students. */
    DRAFT,

    /** Running. Students and teachers may take part in the course chats. */
    ACTIVE,

    /** Finished. Direct student chats are revoked and the group channel turns read-only. */
    ARCHIVED,

    /** Turned off, neither running nor archived. Treated as not active for every permission. */
    DISABLED;

    /**
     * Returns whether the course is running.
     *
     * @return true only for {@link #ACTIVE}.
     */
    public boolean isActive() {
        return this == ACTIVE;
    }
}
