package ar.edu.utn.frc.tup.p4.assistant.infrastructure;

import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantException;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantLlmClient;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantMessage;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepResult;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantTool;
import ar.edu.utn.frc.tup.p4.assistant.domain.CodeFragment;
import ar.edu.utn.frc.tup.p4.assistant.domain.ToolCall;
import ar.edu.utn.frc.tup.p4.config.CohortOrganizationResolver;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Client of {@code POST /assistant/steps} of the LLM service through the gateway (contract 07). One JSON answer, or
 * an SSE stream with {@code Accept: text/event-stream}; {@code DELETE /assistant/steps/{id}} cancels. The service
 * token is requested with audience {@code llm-service} and scope {@code llm.assistant.step}.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.tutor", name = "client", havingValue = "http")
@SuppressWarnings({
        "PMD.AvoidDuplicateLiterals",
        "PMD.AvoidFieldNameMatchingMethodName",
        "PMD.AvoidRethrowingException",
        "PMD.CommentSize",
        "PMD.GodClass",
        "PMD.NullAssignment"})
public final class HttpAssistantLlmClient implements AssistantLlmClient {

    /** Rejection of a quota. */
    private static final int TOO_MANY_REQUESTS = 429;

    /** Largest error body read from the llm service. */
    private static final int MAX_ERROR_BODY = 8192;

    /** Failure of the llm service. */
    private static final int BAD_GATEWAY = 502;

    /** Rejection of the request by the llm service. */
    private static final int UNPROCESSABLE = 422;

    /** Bad request, forwarded only when it carries a catalog code. */
    private static final int BAD_REQUEST = 400;

    /** Slug of a conversation the llm service refuses for its length or size. */
    static final String CONVERSATION_TOO_LONG = "ai-conversation-too-long";

    /** Slug of any other request the llm service rejects. */
    static final String REQUEST_REJECTED = "ai-request-rejected";

    /** Catalog code of a value over its maximum. */
    private static final String TOO_LONG_CODE = "VALIDATION_TOO_LONG";

    /** Numeric parameters of a rejection that are safe to forward. */
    private static final List<String> SAFE_PARAMS = List.of("max", "count", "max_chars", "chars");

    /** Slug of a failure of the llm service. */
    private static final String UPSTREAM = "ai-upstream-error";

    /** Client pointed at the gateway. */
    private final RestClient http;

    /** Service token provider. */
    private final ServiceTokenClient tokens;

    /** Endpoint settings. */
    private final AssistantProperties.Http properties;

    /** JSON writer and reader. */
    private final JsonMapper json;

    /**
     * Creates the client.
     * @param assistantRestClient gateway client with the assistant timeouts
     * @param serviceTokenClient service token provider
     * @param assistantProperties endpoint settings
     * @param jsonMapper JSON writer and reader
     */
    public HttpAssistantLlmClient(@org.springframework.beans.factory.annotation.Qualifier(
            AssistantHttpConfiguration.CLIENT_BEAN) RestClient assistantRestClient,
            ServiceTokenClient serviceTokenClient, AssistantProperties assistantProperties, JsonMapper jsonMapper) {
        this.http = assistantRestClient;
        this.tokens = serviceTokenClient;
        this.properties = assistantProperties.http();
        this.json = jsonMapper;
    }

    @Override
    public AssistantStepResult step(StepCall call) {
        String uri = CohortOrganizationResolver.withOrganization(properties.stepsPath(), call.organizationId());
        String body = body(call).toString();
        try {
            JsonNode answer = withToken(call.organizationId(), token -> http.post().uri(uri)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .header("Idempotency-Key", call.idempotencyKey().toString())
                    .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON).body(body)
                    .retrieve().body(JsonNode.class));
            return result(answer);
        } catch (HttpClientErrorException.TooManyRequests quota) {
            throw quota(quota);
        } catch (HttpClientErrorException failed) {
            throw mapError(failed.getStatusCode().value(), failed.getResponseBodyAsString(), failed);
        } catch (AssistantException known) {
            throw known;
        } catch (RestClientException failure) {
            throw upstream(failure);
        }
    }

    @Override
    public void stream(StepCall call, Consumer<StreamEvent> events) {
        String uri = CohortOrganizationResolver.withOrganization(properties.stepsPath(), call.organizationId());
        String body = body(call).toString();
        try {
            withToken(call.organizationId(), token -> http.post().uri(uri)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .header("Idempotency-Key", call.idempotencyKey().toString())
                    .contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_EVENT_STREAM).body(body)
                    .exchange((request, response) -> {
                        if (response.getStatusCode().value() == TOO_MANY_REQUESTS) {
                            throw new AssistantException(TOO_MANY_REQUESTS, "ai-quota-exceeded",
                                    "The AI quota is exhausted", response.getHeaders().getFirst("Retry-After"), null);
                        }
                        if (response.getStatusCode().isError()) {
                            throw mapError(response.getStatusCode().value(), bodyOf(response.getBody()), null);
                        }
                        read(response.getBody(), events);
                        return Boolean.TRUE;
                    }, true));
        } catch (AssistantException | StreamCancelled known) {
            throw known;
        } catch (RestClientException failure) {
            throw upstream(failure);
        }
    }

    @Override
    public void cancel(UUID organizationId, String stepId) {
        String uri = CohortOrganizationResolver.withOrganization(properties.stepsPath() + "/" + stepId,
                organizationId);
        try {
            withToken(organizationId, token -> http.delete().uri(uri)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token).retrieve().toBodilessEntity());
        } catch (RestClientException | AssistantException failure) {
            log.warn("Cancel of step {} could not reach the AI service: {}", stepId,
                    failure.getClass().getSimpleName());
        }
    }

    private <T> T withToken(UUID organizationId, Function<String, T> call) {
        try {
            return call.apply(tokens.token(properties.audience(), properties.scope(), organizationId));
        } catch (HttpClientErrorException.Unauthorized unauthorized) {
            tokens.invalidate(properties.audience(), properties.scope(), organizationId);
            return call.apply(tokens.token(properties.audience(), properties.scope(), organizationId));
        }
    }

    private void read(java.io.InputStream stream, Consumer<StreamEvent> events) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String name = null;
            StringBuilder data = new StringBuilder();
            String line = reader.readLine();
            while (line != null) {
                if (line.isEmpty()) {
                    dispatch(name, data, events);
                    name = null;
                    data.setLength(0);
                } else if (line.startsWith("event:")) {
                    name = line.substring("event:".length()).trim();
                } else if (line.startsWith("data:")) {
                    data.append(line.substring("data:".length()).trim());
                }
                line = reader.readLine();
            }
            dispatch(name, data, events);
        } catch (IOException broken) {
            throw new AssistantException(BAD_GATEWAY, UPSTREAM, "The AI stream was interrupted", null, broken);
        }
    }

    private void dispatch(String name, StringBuilder data, Consumer<StreamEvent> events) {
        if (name == null || data.isEmpty()) {
            return;
        }
        try {
            events.accept(new StreamEvent(name, json.readTree(data.toString())));
        } catch (JacksonException malformed) {
            throw new AssistantException(BAD_GATEWAY, UPSTREAM, "The AI service sent an unreadable event", null,
                    malformed);
        }
    }

    private ObjectNode body(StepCall call) {
        ObjectNode root = json.createObjectNode().put("assistance", call.assistance());
        ArrayNode messages = root.putArray("messages");
        for (AssistantMessage message : call.messages()) {
            ObjectNode item = messages.addObject().put("role", message.role()).put("content", message.content());
            if (message.toolCalls() != null) {
                item.set("tool_calls", flatCalls(message.toolCalls()));
            }
            if (message.toolCallId() != null) {
                item.put("tool_call_id", message.toolCallId());
            }
        }
        ArrayNode tools = root.putArray("tools");
        for (AssistantTool tool : call.tools()) {
            tools.add(flatTool(tool.definition()));
        }
        if (call.expectedSolution() != null) {
            root.put("expected_solution", call.expectedSolution());
        }
        ObjectNode context = root.putObject("attempt_context").put("attempt_id", call.attemptId())
                .put("student_id", call.studentId()).put("attempt_mode", call.attemptMode());
        if (call.courseCohortId() != null) {
            context.put("course_id", call.courseCohortId());
        }
        if (call.language() != null) {
            context.put("language", call.language());
        }
        if (call.turnId() != null) {
            context.put("turn_id", call.turnId());
        }
        if (call.studentKeyMode() != null) {
            context.put("student_key_mode", call.studentKeyMode());
        }
        if (call.tokenCap() != null) {
            context.put("token_cap", call.tokenCap().intValue());
        }
        return root;
    }

    // Flat tool of contract 07: name, description, parameters (the OpenAI function wrapper is removed).
    private ObjectNode flatTool(JsonNode declared) {
        JsonNode function = declared.has("function") ? declared.get("function") : declared;
        ObjectNode flat = json.createObjectNode().put("name", function.path("name").asString(""));
        if (function.has("description")) {
            flat.put("description", function.path("description").asString(""));
        }
        if (function.has("parameters")) {
            flat.set("parameters", function.get("parameters"));
        }
        return flat;
    }

    // Flat tool calls of an assistant message: id, name and arguments as a JSON string.
    private ArrayNode flatCalls(JsonNode calls) {
        ArrayNode flat = json.createArrayNode();
        for (JsonNode call : calls) {
            JsonNode function = call.has("function") ? call.get("function") : call;
            JsonNode arguments = function.path("arguments");
            flat.addObject().put("id", call.path("id").asString("")).put("name", function.path("name").asString(""))
                    .put("arguments", arguments.isString() ? arguments.asString() : arguments.toString());
        }
        return flat;
    }

    private AssistantStepResult result(JsonNode answer) {
        if (answer == null || !answer.isObject()) {
            throw new AssistantException(BAD_GATEWAY, UPSTREAM, "The AI service returned an invalid answer");
        }
        List<CodeFragment> fragments = new ArrayList<>();
        for (JsonNode fragment : answer.path("code_fragments")) {
            fragments.add(new CodeFragment(fragment.path("language").asString(""), fragment.path("lines").asInt(0),
                    fragment.path("fingerprint").asString(""), fragment.path("normalized_fingerprint").asString("")));
        }
        List<ToolCall> calls = new ArrayList<>();
        for (JsonNode call : answer.path("tool_calls")) {
            JsonNode function = call.has("function") ? call.get("function") : call;
            JsonNode arguments = function.path("arguments");
            calls.add(new ToolCall(call.path("id").asString(""), function.path("name").asString(""),
                    arguments.isString() ? arguments.asString() : arguments.toString()));
        }
        JsonNode usage = answer.path("usage");
        return new AssistantStepResult(answer.path("step_id").asString(null), answer.path("content").asString(""),
                List.copyOf(fragments), List.copyOf(calls), answer.path("intent_label").asString(null),
                answer.path("finish_reason").asString("stop"), usage.path("prompt_tokens").asLong(0),
                usage.path("completion_tokens").asLong(0), usage.path("cached_tokens").asLong(0),
                usage.path("latency_ms").asLong(0), answer.path("guard_action").asString(null),
                answer.path("provider").asString(null), answer.path("model").asString(null),
                answer.path("credential_scope").asString(null),
                AssistantStepResult.skippedKeysOf(answer.path("skipped_keys")),
                answer.path("classifier_status").asString(null));
    }

    private AssistantException mapError(int status, String body, Throwable cause) {
        if (status == UNPROCESSABLE || status == BAD_REQUEST) {
            // A validation error of the llm service is a rejection the client can classify, not a failure of it.
            return rejection(status, body, cause);
        }
        try {
            JsonNode problem = json.readTree(body == null ? "" : body);
            if (problem != null) {
                return AssistantException.fromUpstream(status, problem);
            }
        } catch (JacksonException unreadable) {
            log.debug("The AI service returned an unreadable error");
        }
        return new AssistantException(BAD_GATEWAY, UPSTREAM, "The AI service is not available", null, cause);
    }

    private static String bodyOf(java.io.InputStream stream) {
        try (stream) {
            return new String(stream.readNBytes(MAX_ERROR_BODY), StandardCharsets.UTF_8);
        } catch (IOException unreadable) {
            return "";
        }
    }

    private static AssistantException quota(HttpClientErrorException.TooManyRequests failure) {
        HttpHeaders headers = failure.getResponseHeaders();
        return new AssistantException(TOO_MANY_REQUESTS, "ai-quota-exceeded", "The AI quota is exhausted",
                headers == null ? null : headers.getFirst("Retry-After"), failure);
    }

    // A validation error of the llm service becomes a 422 with a stable slug and only the numeric limits. A 400 is
    // forwarded only when it carries a catalog code; anything else is a failure of the service.
    private AssistantException rejection(int status, String raw, Throwable cause) {
        JsonNode problem = parse(raw);
        boolean coded = problem.path("code").isString();
        if (status != UNPROCESSABLE && !coded) {
            return new AssistantException(BAD_GATEWAY, UPSTREAM, "The AI service is not available", null, cause);
        }
        java.util.Map<String, Object> params = new java.util.LinkedHashMap<>();
        collect(problem.path("params"), params);
        for (JsonNode error : problem.path("errors")) {
            collect(error.path("params"), params);
        }
        String detail = problem.path("detail").asString("").toLowerCase(java.util.Locale.ROOT);
        boolean tooLong = TOO_LONG_CODE.equals(problem.path("code").asString(""))
                || fieldTooLong(problem.path("errors"))
                || params.containsKey("max") || params.containsKey("max_chars")
                || detail.contains("supera el tama\u00f1o m\u00e1ximo") || detail.contains("too many")
                || detail.contains("too large");
        log.warn("The AI service rejected a step with {} ({}), classified as {}", status,
                problem.path("code").asString("no code"), tooLong ? CONVERSATION_TOO_LONG : REQUEST_REJECTED);
        return tooLong
                ? AssistantException.rejected(UNPROCESSABLE, CONVERSATION_TOO_LONG,
                        "The conversation is too long for the assistant", params)
                : AssistantException.rejected(UNPROCESSABLE, REQUEST_REJECTED,
                        "The AI service rejected the request", params);
    }

    private static boolean fieldTooLong(JsonNode errors) {
        for (JsonNode error : errors) {
            if (TOO_LONG_CODE.equals(error.path("code").asString(""))) {
                return true;
            }
        }
        return false;
    }

    private JsonNode parse(String raw) {
        try {
            return raw == null || raw.isBlank() ? json.createObjectNode() : json.readTree(raw);
        } catch (JacksonException malformed) {
            return json.createObjectNode();
        }
    }

    private static void collect(JsonNode source, java.util.Map<String, Object> target) {
        for (String name : SAFE_PARAMS) {
            if (source.path(name).isIntegralNumber()) {
                target.put(name, source.path(name).asLong());
            }
        }
    }

    private static AssistantException upstream(RestClientException failure) {
        return new AssistantException(BAD_GATEWAY, UPSTREAM, "The AI service is not available", null, failure);
    }
}
