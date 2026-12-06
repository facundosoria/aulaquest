package com.utn.socialnotifications.chat.model;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;

/**
 * Role the author held when the message was written, kept on the message itself so the history
 * still reads correctly after somebody's role changes.
 *
 * <p>The four person roles are the ones the gateway injects in {@code X-User-Roles}. {@link #AGENT}
 * is not one of them: it is the role of the AI agent, and the schema requires it to be used exactly
 * when the author type is {@link AuthorType#AGENT}.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public enum AuthorRole {

    /** Student. */
    STUDENT,

    /** Teacher. */
    PROFESSOR,

    /** Platform admin. */
    ADMIN,

    /** Staff manager. */
    GESTOR,

    /** The AI agent. */
    AGENT;

    /**
     * Maps a participant role to the author role stored on a message.
     *
     * @param role role of the person writing.
     * @return matching author role.
     */
    public static AuthorRole from(final ParticipantRole role) {
        return valueOf(role.name());
    }
}
