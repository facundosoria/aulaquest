package com.utn.tpi.roadmap.models;

/**
 * How the AI helps in a node that uses it: as a Socratic tutor or as an agent.
 * Not to be confused with {@link AiRoles}, which says which assistants exist.
 */
public enum AiMode {
    /** Socratic tutor: guides with questions, never writes the solution. */
    TUTOR,
    /** Agent: answers with code; its {@link AgentLevel} says how far it can go. */
    AGENT
}
