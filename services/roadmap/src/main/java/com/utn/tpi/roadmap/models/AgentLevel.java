package com.utn.tpi.roadmap.models;

/** How far an agent may go when the node's {@link AiMode} is {@link AiMode#AGENT}. */
public enum AgentLevel {
    /** Ask-style assistance: answers questions with code, the student edits. */
    ASSISTED,
    /** Agent-style assistance: edits files in the workspace. */
    AGENTIC
}
