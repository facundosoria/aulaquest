package com.utn.socialnotifications.chat.model;

/**
 * Who wrote a message. The agent is never a person, and a message written by the agent must never
 * trigger another agent invocation.
 */
@SuppressWarnings("PMD.CommentSize")
public enum AuthorType {

    /** A person. */
    USER,

    /** The AI agent answering an @agente mention. */
    AGENT
}
