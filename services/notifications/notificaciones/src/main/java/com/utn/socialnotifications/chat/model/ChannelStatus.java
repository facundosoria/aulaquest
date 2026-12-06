package com.utn.socialnotifications.chat.model;

import com.utn.socialnotifications.chat.conversation.RoomAccess;

/**
 * Whether a channel accepts messages. {@code READ_ONLY} is the only non-writable state: it serves
 * both an archived course and a revoked one-to-one, so there is no separate blocked-by-archive
 * state.
 *
 * <p>The policy's {@link RoomAccess} also carries whether the channel is still listed. That is not
 * a third status here: a channel that left the directory is {@code READ_ONLY} with
 * {@code archivedAt} set, so nothing is lost in the translation.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public enum ChannelStatus {

    /** Created but not visible to students yet. */
    DRAFT,

    /** Listed and writable. */
    ACTIVE,

    /** Listed or archived, but closed for writing. */
    READ_ONLY;

    /**
     * Maps the policy's access decision to the persisted status.
     *
     * @param access access decided by the conversation policy.
     * @return matching status.
     */
    public static ChannelStatus from(final RoomAccess access) {
        return switch (access) {
            case OPEN -> ACTIVE;
            case CLOSED, HIDDEN -> READ_ONLY;
        };
    }
}
