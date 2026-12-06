package ar.edu.utn.frc.tup.p4.assistant.application;

import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantException;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantMessage;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantRequest;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantTool;

import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Parses the subset of the OpenAI chat-completions request the assistant accepts (contract 06): {@code model},
 * {@code messages[]} with a role, {@code tools[]}, {@code tool_choice} and {@code stream}. Every other member is
 * ignored and never forwarded. A body that does not parse, an unknown role or an empty {@code messages} is
 * {@code ai-request-invalid}.
 */
@Component
@SuppressWarnings({
        "PMD.AvoidFieldNameMatchingMethodName",
        "PMD.CognitiveComplexity",
        "PMD.CommentSize",
        "PMD.GodClass",
        "PMD.PreserveStackTrace"})
public class OpenAiRequestParser {

    /** Slug of a malformed request. */
    public static final String INVALID = "ai-request-invalid";

    /** HTTP status of a malformed request. */
    private static final int BAD_REQUEST = 400;

    /** Roles the request may use; {@code developer} is the newer name of {@code system}. */
    private static final Set<String> ROLES = Set.of("system", "user", "assistant", "tool", "developer");

    /** JSON reader. */
    private final JsonMapper json;

    /**
     * Creates the parser.
     * @param jsonMapper JSON reader
     */
    public OpenAiRequestParser(JsonMapper jsonMapper) {
        this.json = jsonMapper;
    }

    /**
     * Parses a request body.
     * @param body the raw body
     * @return the parsed request
     * @throws AssistantException {@code ai-request-invalid} when the body is not acceptable
     */
    public AssistantRequest parse(String body) {
        JsonNode root;
        try {
            root = json.readTree(body == null ? "" : body);
        } catch (JacksonException malformed) {
            throw invalid("The body is not valid JSON");
        }
        if (root == null || !root.isObject()) {
            throw invalid("The body must be a JSON object");
        }
        JsonNode stream = root.get("stream");
        if (stream != null && !stream.isNull() && !stream.isBoolean()) {
            throw invalid("stream must be a boolean");
        }
        JsonNode model = root.get("model");
        return new AssistantRequest(model == null || !model.isString() ? "" : model.asString(),
                messages(root.get("messages")), tools(root.get("tools")), stream != null && stream.asBoolean(false));
    }

    private List<AssistantMessage> messages(JsonNode node) {
        if (node == null || !node.isArray() || node.isEmpty()) {
            throw invalid("messages must be a non-empty array");
        }
        List<AssistantMessage> messages = new ArrayList<>();
        for (JsonNode item : node) {
            if (!item.isObject() || !item.path("role").isString()) {
                throw invalid("every message needs a role");
            }
            String role = item.path("role").asString().toLowerCase(Locale.ROOT);
            if (!ROLES.contains(role)) {
                throw invalid("unknown message role");
            }
            JsonNode calls = item.get("tool_calls");
            JsonNode callId = item.get("tool_call_id");
            messages.add(new AssistantMessage("developer".equals(role) ? AssistantRequest.SYSTEM : role,
                    text(item.get("content")), calls != null && calls.isArray() ? calls : null,
                    callId != null && callId.isString() ? callId.asString() : null));
        }
        return List.copyOf(messages);
    }

    private String text(JsonNode content) {
        if (content == null || content.isNull()) {
            return "";
        }
        if (content.isString()) {
            return content.asString();
        }
        if (content.isArray()) {
            StringBuilder joined = new StringBuilder();
            for (JsonNode part : content) {
                JsonNode text = part.isString() ? part : part.get("text");
                if (text != null && text.isString()) {
                    if (!joined.isEmpty()) {
                        joined.append('\n');
                    }
                    joined.append(text.asString());
                }
            }
            return joined.toString();
        }
        throw invalid("message content must be a string or an array of parts");
    }

    private List<AssistantTool> tools(JsonNode node) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        if (!node.isArray()) {
            throw invalid("tools must be an array");
        }
        List<AssistantTool> tools = new ArrayList<>();
        for (JsonNode item : node) {
            JsonNode name = item.path("function").path("name");
            if (!name.isString() || name.asString().isBlank()) {
                throw invalid("every tool needs a function name");
            }
            tools.add(new AssistantTool(name.asString(), item));
        }
        return List.copyOf(tools);
    }

    private static AssistantException invalid(String message) {
        return new AssistantException(BAD_REQUEST, INVALID, message);
    }
}
