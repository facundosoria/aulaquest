package com.utn.socialnotifications.chat.dto;

import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Conversation row returned to the other chat owners.
 *
 * @param id room identifier.
 * @param kind conversation kind.
 * @param courseId course binding. Null for staff and admin rooms.
 * @param access whether the room is listed and writable.
 * @param canWrite true when this user may post.
 * @param archive retention flags for Fran and Lucas.
 * @param memberIds participants. Alejo delivers to this list.
 * @param muted true when this user silenced the room. Their own preference, invisible to the rest.
 * @param members the same participants, each with the role they hold in the room.
 * @param lastMessageAt when the newest message every member can read was written; null while the
 *     room has none. The chat list puts the most recent room first.
 */
@SuppressWarnings({"PMD.CommentSize", "checkstyle:ParameterNumber"})
public record ConversationResponse(
        UUID id,
        RoomKind kind,
        UUID courseId,
        RoomAccess access,
        boolean canWrite,
        ArchiveFlags archive,
        List<UUID> memberIds,
        boolean muted,
        List<ConversationMemberResponse> members,
        Instant lastMessageAt) {

    /**
     * Builds a row without the time of its newest message, for the callers that only describe access.
     *
     * @param roomId room identifier.
     * @param roomKind conversation kind.
     * @param roomCourseId course binding. Null for staff and admin rooms.
     * @param roomAccess whether the room is listed and writable.
     * @param writable true when this user may post.
     * @param archiveFlags retention flags.
     * @param participants participants.
     * @param silenced true when this user silenced the room.
     * @param roster the same participants, with their role.
     */
    public ConversationResponse(final UUID roomId, final RoomKind roomKind, final UUID roomCourseId,
                                final RoomAccess roomAccess, final boolean writable,
                                final ArchiveFlags archiveFlags, final List<UUID> participants,
                                final boolean silenced, final List<ConversationMemberResponse> roster) {
        this(roomId, roomKind, roomCourseId, roomAccess, writable, archiveFlags, participants, silenced, roster,
                null);
    }

    /**
     * Builds a row for a reader with no mute preference of their own.
     *
     * <p>A room nobody silenced is the default, so the callers that describe a room without a
     * caller, and the rules that only care about access, keep their shape (HU3/17, T04).</p>
     *
     * @param roomId room identifier.
     * @param roomKind conversation kind.
     * @param roomCourseId course binding. Null for staff and admin rooms.
     * @param roomAccess whether the room is listed and writable.
     * @param writable true when this user may post.
     * @param archiveFlags retention flags.
     * @param participants participants.
     */
    public ConversationResponse(final UUID roomId, final RoomKind roomKind, final UUID roomCourseId,
                                final RoomAccess roomAccess, final boolean writable,
                                final ArchiveFlags archiveFlags, final List<UUID> participants) {
        this(roomId, roomKind, roomCourseId, roomAccess, writable, archiveFlags, participants, false, List.of(),
                null);
    }
}
