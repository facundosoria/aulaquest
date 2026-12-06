package com.utn.socialnotifications.chat.conversation;

/**
 * What happens to a room when its course is archived.
 */
@SuppressWarnings("PMD.CommentSize")
public enum ArchiveEffect {

    /** The room leaves the list. Messages stay under the academic retention regime. */
    RETAIN_UNDER_REGIME,

    /** Social, direct, staff and admin rooms: archiving the course does not touch them. */
    UNTOUCHED
}
