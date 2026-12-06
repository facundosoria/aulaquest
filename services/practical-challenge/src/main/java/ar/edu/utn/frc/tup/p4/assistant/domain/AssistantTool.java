package ar.edu.utn.frc.tup.p4.assistant.domain;

import tools.jackson.databind.JsonNode;

/**
 * A tool the client declared, as it came in the request.
 *
 * @param name function name
 * @param definition the whole declaration, forwarded unchanged when the tool is allowed
 */
@SuppressWarnings("PMD.CommentSize")
public record AssistantTool(String name, JsonNode definition) {
}
