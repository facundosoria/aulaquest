package ar.edu.utn.frc.tup.p4.assistant.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Durable record of the assistant steps (idempotent replay) and of the agent turns (caps).
 */
@SuppressWarnings("PMD.CommentSize")
public interface AssistantStepStore {

    /**
     * State of a step. {@code ERASED} is set by the evidence erasure when the matching {@code AI_REQUEST} or
     * {@code AI_RESPONSE} is erased: the stored answer is removed and a replay of the key is refused.
     */
    enum Status { PENDING, DONE, FAILED, CANCELLED, ERASED }

    /**
     * A stored step.
     *
     * @param sessionId session
     * @param idempotencyKey key given by the client
     * @param requestHash hash of the request body
     * @param status state
     * @param stepId step id returned to the client, or null while pending
     * @param llmStepId step id of the LLM service, or null
     * @param response stored JSON response of a finished step, or null
     * @param organizationId owner
     * @param turnId turn the step belongs to, or null
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    record Step(UUID sessionId, UUID idempotencyKey, String requestHash, Status status, String stepId,
            String llmStepId, String response, UUID organizationId, UUID turnId) {
    }

    /**
     * Counters of an agent turn.
     *
     * @param steps steps run
     * @param tokens tokens used (prompt plus completion), the counter the turn cap reads
     * @param toolCalls tool calls allowed
     * @param startedAt moment the first step started
     * @param finishedReason why it ended, or null while it runs
     * @param promptTokens prompt tokens summed over the steps
     * @param completionTokens completion tokens summed over the steps
     * @param cachedTokens cached prompt tokens summed over the steps (a subset of {@code promptTokens})
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    record Turn(int steps, long tokens, int toolCalls, Instant startedAt, String finishedReason, long promptTokens,
            long completionTokens, long cachedTokens) {

        /**
         * A turn whose tokens are known only as one total.
         * @param stepCount steps run
         * @param tokenTotal tokens used
         * @param callCount tool calls allowed
         * @param start moment the first step started
         * @param reason why it ended, or null while it runs
         */
        public Turn(int stepCount, long tokenTotal, int callCount, Instant start, String reason) {
            this(stepCount, tokenTotal, callCount, start, reason, 0L, 0L, 0L);
        }
    }

    /**
     * Reserves a step.
     * @param step the new step, PENDING
     * @param attemptId attempt of the session
     * @return true when reserved, false when the key already exists
     */
    boolean reserve(Step step, String attemptId);

    /**
     * Reserves a step and marks whether it starts a student turn (the budget counts those marks).
     * @param step the new step, PENDING
     * @param attemptId attempt of the session
     * @param startsTurn true when the step starts a turn (it is not a continuation of a tool round)
     * @return true when reserved, false when the key already exists
     */
    boolean reserve(Step step, String attemptId, boolean startsTurn);

    /**
     * Tells whether the attempt already has a counted step (PENDING, DONE or ERASED) of the turn. A turn is identified
     * by its turn id inside the attempt, so a step of a turn that has one is not the start of a new turn.
     * @param attemptId attempt
     * @param turnId turn id chosen by the client
     * @return true when a counted step with that turn id exists
     */
    boolean hasCountedStepOfTurn(String attemptId, UUID turnId);

    /**
     * Counts what an attempt consumed of its usage budget. Only steps in PENDING, DONE or ERASED count: a FAILED or
     * CANCELLED step never reached the model and consumes nothing.
     * @param attemptId attempt
     * @return the counters
     */
    BudgetUsage budgetUsage(String attemptId);

    /**
     * What an attempt has consumed of its usage budget.
     * @param steps counted steps
     * @param turns counted steps that start a turn
     * @param unmarkedSteps counted steps written before the start mark existed (null mark)
     */
    record BudgetUsage(int steps, int turns, int unmarkedSteps) {
    }

    /**
     * Finds a step by session and key.
     * @param sessionId session
     * @param idempotencyKey key
     * @return the step
     */
    Optional<Step> find(UUID sessionId, UUID idempotencyKey);

    /**
     * Finds a step by the id that was returned to the client or by its key.
     * @param sessionId session
     * @param stepId step id or key text
     * @return the step
     */
    Optional<Step> findByStepId(UUID sessionId, String stepId);

    /**
     * Marks a pending step finished; a terminal state cannot be overwritten.
     * @param sessionId session
     * @param idempotencyKey key
     * @param status DONE, FAILED or CANCELLED
     * @param stepId id returned to the client
     * @param llmStepId id of the LLM service, or null
     * @param response JSON response to replay, or null
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    void finish(UUID sessionId, UUID idempotencyKey, Status status, String stepId, String llmStepId,
            String response);

    /**
     * Records the LLM step id of a step that runs.
     * @param sessionId session
     * @param idempotencyKey key
     * @param llmStepId id of the LLM service
     */
    void attachLlmStep(UUID sessionId, UUID idempotencyKey, String llmStepId);

    /**
     * Reads a turn.
     * @param sessionId session
     * @param turnId turn
     * @return its counters, empty before the first step
     */
    Optional<Turn> turn(UUID sessionId, UUID turnId);

    /**
     * Adds the effect of a step to a turn, creating it at the first step.
     * @param sessionId session
     * @param turnId turn
     * @param attemptId attempt
     * @param organizationId owner
     * @param usage what the step used
     * @param stepStartedAt the moment the step started; the turn starts there when this is its first step
     * @param now the moment the step ended
     */
    void addToTurn(UUID sessionId, UUID turnId, String attemptId, UUID organizationId, StepUsage usage,
            Instant stepStartedAt, Instant now);

    /**
     * What one step added to its turn.
     * @param promptTokens prompt tokens used by the step
     * @param completionTokens completion tokens used by the step
     * @param cachedTokens cached prompt tokens of the step
     * @param toolCalls tool calls allowed in the step
     */
    record StepUsage(long promptTokens, long completionTokens, long cachedTokens, int toolCalls) {
    }

    /**
     * Ends a turn, once.
     * @param sessionId session
     * @param turnId turn
     * @param reason end, cap, cancelled or error
     * @return true when this call ended it, false when it was already ended
     */
    boolean finishTurn(UUID sessionId, UUID turnId, String reason);
}
