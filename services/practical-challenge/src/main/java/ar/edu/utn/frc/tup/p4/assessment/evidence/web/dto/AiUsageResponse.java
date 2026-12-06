package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import ar.edu.utn.frc.tup.p4.assistant.application.AiBudget;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * How a student used AI in an attempt (contract 09, {@code ai-usage}): messages by profile, the cost, how the
 * questions relate to the work that followed, where the lines of code came from and the agent turns. Every figure is
 * zero or null when the attempt has no AI activity. It describes what happened, never the intention of the student.
 *
 * @param attemptId the attempt read
 * @param aiPolicy the policy the requests were made under, or null
 * @param attemptMode PRACTICE or ASSESSMENT, or null
 * @param messagesByProfile questions the student asked by assistant profile
 * @param steps requests the server answered, including the steps the agent took on its own
 * @param promptTokens tokens sent to the model
 * @param completionTokens tokens the model produced
 * @param asksSolutionRatio share of the questions that ask for the solution, or null without questions
 * @param interleaving what the student did after each question
 * @param reAsks questions that repeat the previous one
 * @param policyDenials requests, tools or arguments the policy refused
 * @param codeOriginBreakdown where the lines of code came from
 * @param finalCodeAiSimilarity share of the final code that reads like an answer of the AI, or null when unknown
 * @param turns the agent turns
 * @param aiBudget turns and steps the attempt used of its assistant usage budget, with the turn limit frozen in the
 *        attempt (a null limit is unlimited; steps have no limit); present when the attempt has a budget or ran any
 *        step, absent otherwise
 */
@SuppressWarnings("PMD.CommentSize")
public record AiUsageResponse(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("ai_policy") String aiPolicy,
        @JsonProperty("attempt_mode") String attemptMode,
        @JsonProperty("messages_by_profile") MessagesByProfile messagesByProfile,
        @JsonProperty("steps") long steps,
        @JsonProperty("prompt_tokens") long promptTokens,
        @JsonProperty("completion_tokens") long completionTokens,
        @JsonProperty("asks_solution_ratio") Double asksSolutionRatio,
        @JsonProperty("interleaving") Interleaving interleaving,
        @JsonProperty("re_asks") long reAsks,
        @JsonProperty("policy_denials") long policyDenials,
        @JsonProperty("code_origin_breakdown") CodeOrigin codeOriginBreakdown,
        @JsonProperty("final_code_ai_similarity") Double finalCodeAiSimilarity,
        @JsonProperty("turns") List<Turn> turns,
        @JsonProperty("ai_budget") @JsonInclude(JsonInclude.Include.NON_NULL) AiBudget aiBudget) {

    /** Copies the list so the value stays immutable. */
    public AiUsageResponse {
        turns = List.copyOf(turns);
    }

    /**
     * Builds the usage of an attempt without usage budget figures.
     * @param attemptId the attempt read
     * @param aiPolicy the policy the requests were made under, or null
     * @param attemptMode PRACTICE or ASSESSMENT, or null
     * @param messagesByProfile questions the student asked by assistant profile
     * @param steps requests the server answered
     * @param promptTokens tokens sent to the model
     * @param completionTokens tokens the model produced
     * @param asksSolutionRatio share of the questions that ask for the solution, or null
     * @param interleaving what the student did after each question
     * @param reAsks questions that repeat the previous one
     * @param policyDenials requests, tools or arguments the policy refused
     * @param codeOriginBreakdown where the lines of code came from
     * @param finalCodeAiSimilarity share of the final code that reads like an answer of the AI, or null
     * @param turns the agent turns
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public AiUsageResponse(String attemptId, String aiPolicy, String attemptMode,
            MessagesByProfile messagesByProfile, long steps, long promptTokens, long completionTokens,
            Double asksSolutionRatio, Interleaving interleaving, long reAsks, long policyDenials,
            CodeOrigin codeOriginBreakdown, Double finalCodeAiSimilarity, List<Turn> turns) {
        this(attemptId, aiPolicy, attemptMode, messagesByProfile, steps, promptTokens, completionTokens,
                asksSolutionRatio, interleaving, reAsks, policyDenials, codeOriginBreakdown, finalCodeAiSimilarity,
                turns, null);
    }

    /**
     * Gives the same usage with the budget figures.
     * @param budget turns used with their limit and steps used, or null
     * @return the usage carrying the budget
     */
    public AiUsageResponse withBudget(AiBudget budget) {
        return new AiUsageResponse(attemptId, aiPolicy, attemptMode, messagesByProfile, steps, promptTokens,
                completionTokens, asksSolutionRatio, interleaving, reAsks, policyDenials, codeOriginBreakdown,
                finalCodeAiSimilarity, turns, budget);
    }

    /**
     * Questions by assistant profile.
     *
     * @param tutor questions to the Socratic tutor
     * @param ask questions in the Ask profile
     * @param agent questions in the Agent profile
     */
    public record MessagesByProfile(
            @JsonProperty("tutor") long tutor,
            @JsonProperty("ask") long ask,
            @JsonProperty("agent") long agent) {
    }

    /**
     * What followed the questions; one question can be followed by an edit and by a run.
     *
     * @param requestsFollowedByEdit questions followed by a file edit before the next question
     * @param requestsFollowedByRun questions followed by a run before the next question
     * @param requestsWithoutActivity questions followed by neither
     */
    public record Interleaving(
            @JsonProperty("requests_followed_by_edit") long requestsFollowedByEdit,
            @JsonProperty("requests_followed_by_run") long requestsFollowedByRun,
            @JsonProperty("requests_without_activity") long requestsWithoutActivity) {
    }

    /**
     * Lines of code by origin.
     *
     * @param humanLines lines that appeared as typing
     * @param agentAppliedLines lines of agent edits kept as they were
     * @param agentAppliedThenEditedLines lines of agent edits the student changed afterwards
     * @param aiPastedLines lines pasted next to code the AI returned
     * @param unknownLines lines the evidence cannot place
     */
    public record CodeOrigin(
            @JsonProperty("human_lines") long humanLines,
            @JsonProperty("agent_applied_lines") long agentAppliedLines,
            @JsonProperty("agent_applied_then_edited_lines") long agentAppliedThenEditedLines,
            @JsonProperty("ai_pasted_lines") long aiPastedLines,
            @JsonProperty("unknown_lines") long unknownLines) {
    }

    /**
     * One agent turn.
     *
     * @param turnId the turn
     * @param startedAt when it started, in UTC
     * @param steps the steps it took
     * @param reason how it ended: end, cap, cancelled or error
     * @param questionPreview the first 120 characters of what the student asked, or null
     * @param initiator who started the turn: STUDENT or AGENT, or null
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Turn(
            @JsonProperty("turn_id") String turnId,
            @JsonProperty("started_at") String startedAt,
            @JsonProperty("steps") long steps,
            @JsonProperty("reason") String reason,
            @JsonProperty("question_preview") String questionPreview,
            @JsonProperty("initiator") String initiator) {
    }
}
