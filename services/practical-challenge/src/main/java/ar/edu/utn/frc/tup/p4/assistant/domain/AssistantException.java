package ar.edu.utn.frc.tup.p4.assistant.domain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tools.jackson.databind.JsonNode;

/**
 * A failure of the assistant endpoint with the HTTP status and the stable slug the client branches on.
 */
@SuppressWarnings({"PMD.AvoidFieldNameMatchingMethodName", "PMD.CommentSize"})
public class AssistantException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** HTTP status of a failure of the student key. */
    public static final int FAILED_DEPENDENCY = 424;

    /** HTTP status of a conflict. */
    private static final int CONFLICT = 409;

    /** HTTP status of an exhausted quota. */
    private static final int TOO_MANY_REQUESTS = 429;

    /** HTTP status of an upstream failure. */
    private static final int BAD_GATEWAY = 502;

    /** Reasons of a failure of the student key that the llm service may report. */
    private static final Set<String> STUDENT_KEY_REASONS = Set.of("STUDENT_KEY_REQUIRED", "STUDENT_KEY_INVALID",
            "STUDENT_KEY_QUOTA", "STUDENT_KEY_FAILED", "STUDENT_KEY_CHANGED", "STUDENT_KEY_SUSPENDED");

    /** Error code of the llm service for a failure of the student key. */
    private static final String STUDENT_KEY_CODE = "LLM_STUDENT_KEY";

    /** Error code of the llm service for a reached token cap. */
    private static final String TOKEN_CAP_CODE = "LLM_ASSISTANT_TOKEN_CAP_REACHED";

    /** Slug of a failure of the student key. */
    public static final String STUDENT_KEY_SLUG = "ai-student-key";

    /** Prefix of the reasons of a failure of the student key. */
    public static final String STUDENT_KEY_PREFIX = "STUDENT_KEY_";

    /** HTTP status. */
    private final int status;

    /** Stable error slug, for example ai-policy-denied. */
    private final String slug;

    /** Seconds the client should wait before retrying, or null. */
    private final String retryAfter;

    /** Why a denial happened (for example TURN_CAP), sent as {@code params.reason}, or null. */
    private final String reason;

    /** Credential source of the next turn, or null when not applicable. */
    private final String nextTurnSource;

    /** Additional safe error parameters. */
    private final Map<String, Object> params;

    /**
     * Creates the failure.
     * @param httpStatus HTTP status
     * @param errorSlug stable slug
     * @param message safe message
     */
    public AssistantException(int httpStatus, String errorSlug, String message) {
        this(httpStatus, errorSlug, message, null, null);
    }

    /**
     * Creates the failure with a cause and a retry hint.
     * @param httpStatus HTTP status
     * @param errorSlug stable slug
     * @param message safe message
     * @param retry value of Retry-After, or null
     * @param cause the cause, or null
     */
    public AssistantException(int httpStatus, String errorSlug, String message, String retry, Throwable cause) {
        this(httpStatus, errorSlug, message, retry, cause, Extras.NONE);
    }

    /**
     * Creates a failure that tells the client why, under the same slug.
     * @param httpStatus HTTP status
     * @param errorSlug stable slug
     * @param message safe message
     * @param why reason sent as {@code params.reason}
     * @return the failure
     */
    public static AssistantException withReason(int httpStatus, String errorSlug, String message, String why) {
        return new AssistantException(httpStatus, errorSlug, message, null, null, new Extras(why, null, Map.of()));
    }

    /**
     * Creates the failure of a step answered with the student key (slug {@code ai-student-key}).
     * @param message safe message
     * @param why reason, one of the {@code STUDENT_KEY_*} codes of the llm service
     * @param source credential source for the next turn
     * @return the failure
     */
    public static AssistantException studentKey(String message, String why, String source) {
        return new AssistantException(FAILED_DEPENDENCY, STUDENT_KEY_SLUG, message, null, null,
                new Extras(why, source, Map.of()));
    }

    /**
     * Creates a rejection of the request that carries safe parameters for the client.
     * @param httpStatus HTTP status
     * @param errorSlug stable slug
     * @param message safe message
     * @param safeParams parameters sent as {@code params}
     * @return the failure
     */
    public static AssistantException rejected(int httpStatus, String errorSlug, String message,
            Map<String, Object> safeParams) {
        return new AssistantException(httpStatus, errorSlug, message, null, null, new Extras(null, null, safeParams));
    }

    /**
     * Optional members of a failure.
     * @param why reason sent as {@code params.reason}, or null
     * @param source credential source of the next turn, or null
     * @param parameters additional safe parameters
     */
    private record Extras(String why, String source, Map<String, Object> parameters) {

        /** No optional member. */
        private static final Extras NONE = new Extras(null, null, Map.of());
    }

    private AssistantException(int httpStatus, String errorSlug, String message, String retry, Throwable cause,
            Extras extras) {
        super(message, cause);
        this.params = Map.copyOf(extras.parameters());
        this.nextTurnSource = extras.source();
        this.status = httpStatus;
        this.slug = errorSlug;
        this.retryAfter = retry;
        this.reason = extras.why();
    }

    /** @return the HTTP status */
    public int status() {
        return status;
    }

    /** @return the stable slug */
    public String slug() {
        return slug;
    }

    /** @return the Retry-After value, or null */
    public String retryAfter() {
        return retryAfter;
    }

    /** @return why a denial happened, or null */
    public String reason() {
        return reason;
    }

    /** @return the credential source for the next turn, if applicable */
    public String nextTurnSource() {
        return nextTurnSource;
    }

    /** @return additional safe error parameters */
    public Map<String, Object> params() {
        return params;
    }

    /**
     * Maps an upstream error without exposing unknown payload fields.
     * @param status upstream HTTP status
     * @param body upstream error body
     * @return mapped failure
     */
    public static AssistantException fromUpstream(int status, JsonNode body) {
        AssistantException mapped = null;
        if (status == FAILED_DEPENDENCY) {
            mapped = fromStudentKeyFailure(body);
        } else if (status == CONFLICT) {
            mapped = fromConflict(body);
        } else if (status == TOO_MANY_REQUESTS) {
            mapped = new AssistantException(TOO_MANY_REQUESTS, "ai-quota-exceeded", "The AI quota is exhausted");
        }
        return mapped != null ? mapped
                : new AssistantException(BAD_GATEWAY, "ai-upstream-error", "The AI service is not available");
    }

    private static AssistantException fromStudentKeyFailure(JsonNode body) {
        String reason = body.path("reason").asString("");
        if (!STUDENT_KEY_CODE.equals(body.path("code").asString("")) || !STUDENT_KEY_REASONS.contains(reason)) {
            return null;
        }
        String source = body.path("next_turn_source").asString(null);
        return studentKey("The AI key of the student could not be used", reason, source);
    }

    private static AssistantException fromConflict(JsonNode body) {
        String code = body.path("code").asString("");
        String why = switch (code) {
            case "LLM_FUNCTION_DISABLED" -> "FUNCTION_DISABLED";
            case "LLM_FUNCTION_TEACHER_KEY_ONLY" -> "FUNCTION_TEACHER_KEY_ONLY";
            case "LLM_FUNCTION_MODERATOR_UNAVAILABLE" -> "MODERATOR_UNAVAILABLE";
            case "LLM_ASSISTANT_CLASSIFIER_UNAVAILABLE" -> "ASSISTANT_CLASSIFIER_UNAVAILABLE";
            default -> null;
        };
        if (why != null) {
            return withReason(CONFLICT, "ai-function-unavailable", "The AI function is unavailable", why);
        }
        if (!TOKEN_CAP_CODE.equals(code)) {
            return null;
        }
        Map<String, Object> values = new LinkedHashMap<>();
        for (String field : List.of("used_tokens", "cap_tokens")) {
            if (body.path(field).isNumber()) {
                values.put(field, body.path(field).asLong());
            }
        }
        if (body.path("assistance").isString()) {
            values.put("assistance", body.path("assistance").asString());
        }
        return rejected(CONFLICT, "ai-token-cap-reached", "The AI token cap is reached", values);
    }
}
