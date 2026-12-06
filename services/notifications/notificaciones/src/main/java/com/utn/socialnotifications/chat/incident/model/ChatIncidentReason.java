package com.utn.socialnotifications.chat.incident.model;

/**
 * Originating reason for retaining chat message evidence (HU 5/3 - T01, RF-CHT-14).
 */
@SuppressWarnings("PMD.CommentSize")
public enum ChatIncidentReason {

    /** Message reported explicitly by another user in the chat. */
    USER_REPORT,

    /** Message automatically blocked by moderation filter. */
    MODERATION_BLOCK
}
