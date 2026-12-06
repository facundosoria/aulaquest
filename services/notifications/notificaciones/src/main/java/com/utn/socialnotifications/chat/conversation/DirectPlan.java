package com.utn.socialnotifications.chat.conversation;

import java.util.UUID;

/**
 * Room the rules allow, including what Fran must do on archive.
 *
 * @param kind conversation kind.
 * @param courseId course binding. Absent for staff and admin rooms.
 * @param access whether the room is listed and writable.
 * @param archiveEffect retention instruction for course archive.
 * @param aiInteractionsPreserved true when @agente turns survive a social purge.
 * @param pendingModerationKept true when a purge must leave moderation rows in place.
 * @param academicRecord true when the room belongs to the academic record (HU3/1 asks it for the
 *        course group, whose social rows are still purged).
 */
@SuppressWarnings("PMD.CommentSize")
public record DirectPlan(
        RoomKind kind,
        UUID courseId,
        RoomAccess access,
        ArchiveEffect archiveEffect,
        boolean aiInteractionsPreserved,
        boolean pendingModerationKept,
        boolean academicRecord) {
}
