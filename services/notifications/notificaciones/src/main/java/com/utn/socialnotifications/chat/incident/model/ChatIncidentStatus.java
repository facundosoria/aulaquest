package com.utn.socialnotifications.chat.incident.model;

/**
 * Lifecycle status of an exceptional chat incident (HU 5/3 - T01, BR-01).
 */
@SuppressWarnings("PMD.CommentSize")
public enum ChatIncidentStatus {

    /** Incident is open; associated messages are retained against purges. */
    ABIERTO,

    /** Incident is resolved; associated messages are eligible for purge. */
    RESUELTO
}
