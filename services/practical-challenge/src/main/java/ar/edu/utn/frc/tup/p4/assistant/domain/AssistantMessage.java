package ar.edu.utn.frc.tup.p4.assistant.domain;

import tools.jackson.databind.JsonNode;

/**
 * One message of the OpenAI-shaped request.
 *
 * @param role {@code system}, {@code user}, {@code assistant} or {@code tool}
 * @param content text of the message; parts of a multi-part content are joined with a newline
 * @param toolCalls {@code tool_calls} of an assistant message, or null
 * @param toolCallId {@code tool_call_id} of a tool message, or null
 */
@SuppressWarnings("PMD.CommentSize")
public record AssistantMessage(String role, String content, JsonNode toolCalls, String toolCallId) {
}
