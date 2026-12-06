package com.utn.socialnotifications.chat.model;

/**
 * Retention classification of a chat message (HU 5/1 - T01, RF-CHT-08).
 */
@SuppressWarnings("PMD.CommentSize")
public enum RetentionClass {

    /** Peer-to-peer social chat, purged physically when course is archived. */
    SOCIAL,

    /** Academic or institutional communication, retained under general policy. */
    ACADEMIC,

    /** Pedagogical interaction with AI agent, preserved for evaluation. */
    AI
}
