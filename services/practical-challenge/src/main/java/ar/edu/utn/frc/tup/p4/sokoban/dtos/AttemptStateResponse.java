package ar.edu.utn.frc.tup.p4.sokoban.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The state of a student in a Sokoban challenge.
 *
 * <p>{@code score} is informative only: it is not persisted in any evaluation table nor sent to Motor. Connecting it
 * to the real grading flow is future work outside this subsystem.
 * @param challengeId the challenge being played
 * @param player the current player cell
 * @param playerDir the direction the player faces
 * @param box the current box cell
 * @param unlockedGateIds the gates already solved
 * @param gatesResolved how many gates are solved
 * @param totalGates how many gates the level has
 * @param solved whether the box reached the goal
 * @param score {@code round(resolved / total * 70) + (solved ? 30 : 0)}
 * @param startedAt when the student started
 * @param completedAt when the box reached the goal, absent while unsolved
 * @param blockedByGate the gate that stopped the last move, present only in a move response
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record AttemptStateResponse(
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("player") CellDto player,
        @JsonProperty("player_dir") String playerDir,
        @JsonProperty("box") CellDto box,
        @JsonProperty("unlocked_gate_ids") List<UUID> unlockedGateIds,
        @JsonProperty("gates_resolved") int gatesResolved,
        @JsonProperty("total_gates") int totalGates,
        @JsonProperty("solved") boolean solved,
        @JsonProperty("score") int score,
        @JsonProperty("started_at") Instant startedAt,
        @JsonProperty("completed_at") Instant completedAt,
        @JsonProperty("blocked_by_gate") BlockedGateResponse blockedByGate) {

    /**
     * Returns the same state flagged with the gate that blocked the move.
     * @param gate the blocking gate
     * @return the state carrying the gate
     */
    public AttemptStateResponse blockedBy(BlockedGateResponse gate) {
        return new AttemptStateResponse(challengeId, player, playerDir, box, unlockedGateIds, gatesResolved,
                totalGates, solved, score, startedAt, completedAt, gate);
    }
}
