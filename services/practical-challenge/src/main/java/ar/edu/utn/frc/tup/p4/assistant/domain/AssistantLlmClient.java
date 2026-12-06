package ar.edu.utn.frc.tup.p4.assistant.domain;

import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Port to {@code POST /assistant/steps} of the LLM service.
 */
@SuppressWarnings("PMD.CommentSize")
public interface AssistantLlmClient {

    /**
     * What practical sends for one step.
     *
     * @param organizationId owner of the attempt
     * @param assistance policy of the step: SOCRATIC_TUTOR, ASSISTED or AGENT
     * @param messages messages already sanitised, the first one the platform system prompt
     * @param tools declared tools already filtered by the policy
     * @param expectedSolution reference solution for leak detection only, or null
     * @param attemptId attempt
     * @param studentId student
     * @param courseCohortId cohort, or null
     * @param attemptMode PRACTICE or ASSESSMENT
     * @param language language of the exercise, or null
     * @param idempotencyKey key of the step
     * @param turnId user turn of the step ({@code X-AI-Turn-Id}), or null
     * @param studentKeyMode student-key mode frozen in the attempt, or null to send none
     * @param tokenCap token cap frozen for the level of the step, or null to send none
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    record StepCall(UUID organizationId, String assistance, List<AssistantMessage> messages,
            List<AssistantTool> tools, String expectedSolution, String attemptId, String studentId,
            String courseCohortId, String attemptMode, String language, UUID idempotencyKey, String turnId,
            String studentKeyMode, Integer tokenCap) {

        @Override
        public String toString() {
            return "StepCall[attemptId=" + attemptId + ", expectedSolution=[REDACTED]]";
        }
    }

    /**
     * One event of a streamed step.
     * @param event event name: text_delta, tool_call, usage or end
     * @param data event data
     */
    record StreamEvent(String event, JsonNode data) {
    }

    /**
     * Runs one step and returns the whole answer.
     * @param call the step
     * @return the answer
     */
    AssistantStepResult step(StepCall call);

    /**
     * Runs one step as a stream and hands every event to the consumer, in order, until the stream ends.
     * @param call the step
     * @param events consumer of the events; it throws {@link StreamCancelled} to stop the read
     */
    void stream(StepCall call, Consumer<StreamEvent> events);

    /**
     * Cancels a step that runs on the LLM service. Best effort: a failure is not an error.
     * @param organizationId owner of the attempt
     * @param stepId the LLM step id
     */
    void cancel(UUID organizationId, String stepId);

    /** Thrown by the event consumer to stop reading a stream. */
    class StreamCancelled extends RuntimeException {
        private static final long serialVersionUID = 1L;

        /** Creates the signal. */
        public StreamCancelled() {
            super("stream cancelled", null, false, false);
        }
    }
}
