package com.utn.socialnotifications.chat.moderation.model;

/**
 * Operational lifecycle statuses of a chat moderation incident (HU 4/5 - T03).
 */
public enum IncidentStatus {

    /** Moderation triggered; pending review or action. */
    PENDING,

    /** Active appeal in progress by the student (RF-CHT-14). */
    IN_APPEAL,

    /** Block confirmed by professor after appeal rejection. */
    CONFIRMED,

    /** Incident dismissed after teacher acceptance (false positive). */
    DISMISSED
}
