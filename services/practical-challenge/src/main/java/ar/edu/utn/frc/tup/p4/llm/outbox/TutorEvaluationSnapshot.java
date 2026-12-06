package ar.edu.utn.frc.tup.p4.llm.outbox;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

// Additive T07 Kafka payload; its keys are snake_case like the rest of the contratos-kafka version 8 wire.
/** @param attemptId frozen attempt
 * @param challengeId trusted challenge
 * @param courseCohortId trusted cohort
 * @param learnerId owning student
 * @param conversationId informational provider reference, nullable
 * @param transcript ordered evidence observed at closure */
@SuppressWarnings("PMD.CommentSize")
public record TutorEvaluationSnapshot(@JsonProperty("attempt_id") String attemptId,
        @JsonProperty("challenge_id") String challengeId, @JsonProperty("course_cohort_id") String courseCohortId,
        @JsonProperty("learner_id") String learnerId, @JsonProperty("conversation_id") String conversationId,
        @JsonProperty("transcript") List<Turn> transcript) {

    /** Makes the snapshot independent of subsequent list mutations. */
    public TutorEvaluationSnapshot {
        transcript = List.copyOf(transcript);
    }

    // Whitelisted chat evidence, never an entity or a private provider command.
    /** @param interactionId stable local interaction identity
     * @param position zero-based array position
     * @param role student or tutor
     * @param content original question or validated provider message
     * @param at reservation or response timestamp
     * @param outcome completed, blocked or unavailable at the cutoff
     * @param profile assistant profile (tutor, ask or agent) that took part, absent for the Socratic tutor
     * @param returnedBlocks fingerprints of the code the assistant returned, never the code
     * @param actions tools the agent asked for with their times and what became of each edit */
    public record Turn(@JsonProperty("interaction_id") UUID interactionId, @JsonProperty("position") long position,
            @JsonProperty("role") String role, @JsonProperty("content") String content,
            @JsonProperty("at") Instant at, @JsonProperty("outcome") String outcome,
            @JsonProperty("profile") @JsonInclude(JsonInclude.Include.NON_NULL) String profile,
            @JsonProperty("returned_blocks") @JsonInclude(JsonInclude.Include.NON_NULL)
            List<ReturnedBlock> returnedBlocks,
            @JsonProperty("actions") @JsonInclude(JsonInclude.Include.NON_NULL) List<Action> actions) {
    }

    /** @param fingerprint hash of the returned fragment
     * @param normalizedFingerprint hash of the fragment with its whitespace normalized, nullable
     * @param lines lines of the fragment */
    public record ReturnedBlock(@JsonProperty("fingerprint") String fingerprint,
            @JsonProperty("normalized_fingerprint") @JsonInclude(JsonInclude.Include.NON_NULL)
            String normalizedFingerprint, @JsonProperty("lines") int lines) {
    }

    /** @param toolName tool the agent asked for
     * @param path file it refers to, nullable
     * @param at when the server recorded the call
     * @param allowed whether the policy let it through
     * @param classification what became of an edit, nullable for tools that do not change files */
    public record Action(@JsonProperty("tool_name") String toolName,
            @JsonProperty("path") @JsonInclude(JsonInclude.Include.NON_NULL) String path,
            @JsonProperty("at") Instant at, @JsonProperty("allowed") boolean allowed,
            @JsonProperty("classification") @JsonInclude(JsonInclude.Include.NON_NULL) String classification) {
    }
}
