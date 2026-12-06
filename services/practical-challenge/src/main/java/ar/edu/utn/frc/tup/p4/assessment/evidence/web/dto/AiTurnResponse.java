package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * One agent turn rebuilt from the evidence (contract 09, {@code ai-turns/{turnId}}) as the conversation the student
 * had: the question, what the agent said and asked for in each step, what became of every edit and the final answer.
 * A member without data is left out of the JSON.
 *
 * @param turnId the turn
 * @param startedAt when it started, in UTC
 * @param finishedAt when it finished, in UTC, or null when the turn never reported its end
 * @param reason how it ended: end, cap, cancelled or error, or null
 * @param promptTokens tokens sent to the model
 * @param completionTokens tokens the model produced
 * @param steps the steps, oldest first
 * @param question what the student asked, without the editor block, or null when the evidence has no request
 * @param initiator who started the turn: STUDENT or AGENT, or null
 * @param intent what the question asked for: the label of the llm service, or the local one when it did not come
 * @param editorContext the file the student had open when asking, or null
 * @param answer the last text the student saw, or null when the turn said nothing
 * @param guardAction the cut the output filter made on the answer: NONE, TRIMMED or SOLUTION_HIDDEN, or null
 * @param model the model that gave the answer, or null
 * @param durationMs how long the turn took, or null when it never reported its end
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AiTurnResponse(
        @JsonProperty("turn_id") String turnId,
        @JsonProperty("started_at") String startedAt,
        @JsonProperty("finished_at") String finishedAt,
        @JsonProperty("reason") String reason,
        @JsonProperty("prompt_tokens") long promptTokens,
        @JsonProperty("completion_tokens") long completionTokens,
        @JsonProperty("steps") List<Step> steps,
        @JsonProperty("question") String question,
        @JsonProperty("initiator") String initiator,
        @JsonProperty("intent") String intent,
        @JsonProperty("editor_context") EditorContext editorContext,
        @JsonProperty("answer") String answer,
        @JsonProperty("guard_action") String guardAction,
        @JsonProperty("model") String model,
        @JsonProperty("duration_ms") Long durationMs) {

    /** Copies the list so the value stays immutable. */
    public AiTurnResponse {
        steps = List.copyOf(steps);
    }

    /**
     * The file the student had open when asking.
     *
     * @param activePath the file
     * @param line the cursor line, or null
     * @param neighbourFiles how many other files of the folder came with it
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record EditorContext(
            @JsonProperty("active_path") String activePath,
            @JsonProperty("line") Integer line,
            @JsonProperty("neighbour_files") int neighbourFiles) {
    }

    /**
     * One step of the turn.
     *
     * @param stepId the step
     * @param at when the step happened, in UTC
     * @param intentLabel what the request of the step asked for, or null
     * @param toolCalls the tools the step asked for
     * @param text what the agent said in the step, or null when it only called tools
     * @param guardAction the cut the output filter made on the text, or null
     * @param latencyMs how long the model took, or null
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Step(
            @JsonProperty("step_id") String stepId,
            @JsonProperty("at") String at,
            @JsonProperty("intent_label") String intentLabel,
            @JsonProperty("tool_calls") List<ToolCall> toolCalls,
            @JsonProperty("text") String text,
            @JsonProperty("guard_action") String guardAction,
            @JsonProperty("latency_ms") Long latencyMs) {

        /** Copies the list so the value stays immutable. */
        public Step {
            toolCalls = List.copyOf(toolCalls);
        }
    }

    /**
     * One tool call.
     *
     * @param toolCallId the call inside the turn
     * @param toolName the tool
     * @param path the file it refers to, or null
     * @param allowed whether the policy let it through
     * @param linesAdded lines it added
     * @param linesRemoved lines it removed
     * @param classification AGENT_APPLIED, AGENT_APPLIED_THEN_EDITED, DISCARDED, HUMAN or UNKNOWN for an edit; null
     *                       for a tool that does not change files
     * @param kind READ, LIST, EDIT, COMMAND or OTHER
     * @param command the command of a COMMAND call, or null
     * @param resolution ACCEPTED, REJECTED or MODIFIED for an edit the student resolved, or null
     * @param outputEventId the {@code PTY_COMMAND} that ran a COMMAND call, or null
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public record ToolCall(
            @JsonProperty("tool_call_id") String toolCallId,
            @JsonProperty("tool_name") String toolName,
            @JsonProperty("path") String path,
            @JsonProperty("allowed") boolean allowed,
            @JsonProperty("lines_added") int linesAdded,
            @JsonProperty("lines_removed") int linesRemoved,
            @JsonProperty("classification") String classification,
            @JsonProperty("kind") String kind,
            @JsonProperty("command") String command,
            @JsonProperty("resolution") String resolution,
            @JsonProperty("output_event_id") String outputEventId) {
    }
}
