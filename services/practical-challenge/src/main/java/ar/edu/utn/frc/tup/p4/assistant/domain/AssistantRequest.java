package ar.edu.utn.frc.tup.p4.assistant.domain;

import java.util.List;

/**
 * Parsed subset of the OpenAI chat-completions request.
 *
 * @param model model the client asked for
 * @param messages the conversation, never empty
 * @param tools declared tools, possibly empty
 * @param stream whether the client asked for a stream
 */
public record AssistantRequest(String model, List<AssistantMessage> messages, List<AssistantTool> tools,
        boolean stream) {

    /** Role of a system message. */
    public static final String SYSTEM = "system";

    /** Role of a user message. */
    public static final String USER = "user";

    /** Role of an assistant message. */
    public static final String ASSISTANT = "assistant";

    /** Role of a tool result message. */
    public static final String TOOL = "tool";
}
