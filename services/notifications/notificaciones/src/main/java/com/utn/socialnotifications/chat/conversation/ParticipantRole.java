package com.utn.socialnotifications.chat.conversation;

/**
 * Role used to decide which conversation a person may open.
 *
 * <p>These are the values the gateway injects in {@code X-User-Roles}, spelled exactly as they
 * arrive. They used to be {@code TEACHER} and {@code MANAGER}, which meant every request had to be
 * translated at the edge and a missed translation looked like a person with no role at all.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public enum ParticipantRole {

    /** Student of a course. */
    STUDENT,

    /** Teacher of a course. */
    PROFESSOR,

    /** Platform admin. May open a conversation with any user. */
    ADMIN,

    /** Staff manager. Talks to other staff without a shared course. */
    GESTOR;

    /**
     * Whether people with this role use the chat. Admins and gestores do not: they get no chat
     * notices in the bell, and the chat routes refuse them.
     *
     * @return true for students and professors.
     */
    public boolean usesChat() {
        return this == STUDENT || this == PROFESSOR;
    }

    /**
     * Whether a member with this role must be left out of the chat notices.
     *
     * @param role member role; null when the membership predates roles.
     * @return true for an admin or gestor member.
     */
    public static boolean outOfChat(final ParticipantRole role) {
        return role != null && !role.usesChat();
    }
}
