package com.utn.socialnotifications.chat.conversation;

/**
 * Course lifecycle as chat sees it. Inactive is not archived.
 */
@SuppressWarnings("PMD.CommentSize")
public enum CoursePhase {

    /** Course is running. Student pairs and the group room accept messages. */
    ACTIVE,

    /** Course is stopped but not archived. Existing rows stay; writing depends on the kind. */
    INACTIVE,

    /** Course was archived. Course-bound rooms leave the directory. */
    ARCHIVED
}
