package ar.edu.utn.frc.tup.p4.assistant.domain;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The answer of one assistant step from the LLM service.
 *
 * @param stepId step id assigned by the LLM service
 * @param content text of the answer
 * @param codeFragments fingerprints of its code blocks
 * @param toolCalls tools the model asked for
 * @param intentLabel intent the LLM service classified
 * @param finishReason {@code stop} or {@code tool_calls}
 * @param promptTokens tokens of the prompt
 * @param completionTokens tokens of the completion
 * @param cachedTokens tokens of the prompt served from the provider cache (a subset of {@code promptTokens}), 0 when unknown
 * @param latencyMs upstream duration
 * @param guardAction cut the output filter made (NONE, TRIMMED, SOLUTION_HIDDEN), or null when the LLM service did not say
 * @param provider provider that answered, or null when the llm service did not say
 * @param model model that answered, or null
 * @param credentialScope whose key paid for the step ({@code SYSTEM}, {@code COURSE} or {@code STUDENT}), or null
 * @param skippedKeys student keys the llm service skipped to decide the turn; never the key nor its mask
 * @param classifierStatus {@code OK}, {@code UNAVAILABLE} or {@code UNREADABLE}, or null when the llm service did not say
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record AssistantStepResult(String stepId, String content, List<CodeFragment> codeFragments,
        List<ToolCall> toolCalls, String intentLabel, String finishReason, long promptTokens,
        long completionTokens, long cachedTokens, long latencyMs, String guardAction,
        String provider, String model, String credentialScope, List<SkippedKey> skippedKeys, String classifierStatus) {

    /** Classifier status of a step whose intent was read. */
    public static final String CLASSIFIER_OK = "OK";

    /** Classifier status of a step the classifier could not serve (ASSISTED and AGENT go on). */
    public static final String CLASSIFIER_UNAVAILABLE = "UNAVAILABLE";

    /** Classifier status of an unreadable or low-confidence answer (the step goes on as another intent). */
    public static final String CLASSIFIER_UNREADABLE = "UNREADABLE";

    /**
     * A student key the llm service skipped. It carries the provider and the reason only: never the key nor its mask.
     *
     * @param provider provider of the skipped key
     * @param reason why it was skipped, for example {@code provider_not_admitted}
     */
    public record SkippedKey(String provider, String reason) {
    }

    /**
     * Normalises the optional members: no skipped keys is an empty list.
     * @param stepId step id assigned by the LLM service
     * @param content text of the answer
     * @param codeFragments fingerprints of its code blocks
     * @param toolCalls tools the model asked for
     * @param intentLabel intent the LLM service classified
     * @param finishReason {@code stop} or {@code tool_calls}
     * @param promptTokens tokens of the prompt
     * @param completionTokens tokens of the completion
     * @param cachedTokens cached prompt tokens
     * @param latencyMs upstream duration
     * @param guardAction cut the output filter made, or null
     * @param provider provider that answered, or null
     * @param model model that answered, or null
     * @param credentialScope whose key paid for the step, or null
     * @param skippedKeys keys skipped, or null
     * @param classifierStatus classifier status, or null
     */
    public AssistantStepResult {
        skippedKeys = List.copyOf(Objects.requireNonNullElse(skippedKeys, List.of()));
    }

    /**
     * Reads the {@code skipped_keys} of an llm answer. Only the provider and the reason of each item are kept:
     * whatever else the llm service sent is dropped, so the key and its mask can never reach the evidence.
     * @param skipped the {@code skipped_keys} node, possibly missing
     * @return the skipped keys, empty when none
     */
    public static List<SkippedKey> skippedKeysOf(JsonNode skipped) {
        List<SkippedKey> keys = new ArrayList<>();
        if (skipped != null && skipped.isArray()) {
            for (JsonNode item : skipped) {
                String provider = item.path("provider").asString("");
                if (!provider.isBlank()) {
                    keys.add(new SkippedKey(provider, item.path("reason").asString("")));
                }
            }
        }
        return List.copyOf(keys);
    }

    /**
     * What a step spent: the tokens of the prompt and of the completion, and the upstream duration.
     *
     * @param promptTokens tokens of the prompt
     * @param completionTokens tokens of the completion
     * @param latencyMs upstream duration
     */
    public record Usage(long promptTokens, long completionTokens, long latencyMs) {
    }

    /**
     * Result of a client that does not report the guard action, who answered nor the cached tokens.
     * @param id step id assigned by the LLM service
     * @param text text of the answer
     * @param fragments fingerprints of its code blocks
     * @param calls tools the model asked for
     * @param intent intent the LLM service classified
     * @param finish {@code stop} or {@code tool_calls}
     * @param spent tokens and upstream duration of the step
     */
    public AssistantStepResult(String id, String text, List<CodeFragment> fragments, List<ToolCall> calls,
            String intent, String finish, Usage spent) {
        this(id, text, fragments, calls, intent, finish, spent.promptTokens(), spent.completionTokens(), 0L,
                spent.latencyMs(), null, null, null, null, List.of(), null);
    }
}
