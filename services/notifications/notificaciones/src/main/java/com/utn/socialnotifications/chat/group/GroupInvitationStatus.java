package com.utn.socialnotifications.chat.group;

/**
 * Where an invitation to a friend group stands (HU-06 T03).
 */
@SuppressWarnings("PMD.CommentSize")
public enum GroupInvitationStatus {

    /** Waiting for the invited person. They are not a member yet. */
    PENDING,

    /** The invited person accepted it and joined the group. */
    ACCEPTED,

    /** The invited person declined it. They can be invited again. */
    DECLINED
}
