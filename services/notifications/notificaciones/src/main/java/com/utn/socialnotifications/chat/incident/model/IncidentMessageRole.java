package com.utn.socialnotifications.chat.incident.model;

/**
 * Role of a retained chat message within an incident (HU 5/3 - T01, BR-03).
 */
@SuppressWarnings("PMD.CommentSize")
public enum IncidentMessageRole {

    /** The message that directly triggered the report or moderation block. */
    ORIGIN,

    /** The immediate previous message in the same thread. */
    PREVIOUS_CONTEXT,

    /** The immediate next message in the same thread. */
    NEXT_CONTEXT
}
