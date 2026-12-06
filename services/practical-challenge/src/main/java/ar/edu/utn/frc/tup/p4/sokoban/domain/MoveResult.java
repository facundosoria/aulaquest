package ar.edu.utn.frc.tup.p4.sokoban.domain;

import java.util.UUID;

/**
 * Outcome of one movement attempt.
 * @param player the player cell after the attempt
 * @param box the box cell after the attempt
 * @param moved whether the player changed cell
 * @param blockingGateId the gate that stopped the player, or {@code null} when none did
 * @param solved whether the box is on the goal after the attempt
 */
@SuppressWarnings("PMD.CommentSize")
public record MoveResult(Cell player, Cell box, boolean moved, UUID blockingGateId, boolean solved) {
}
