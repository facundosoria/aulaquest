package ar.edu.utn.frc.tup.p4.sokoban.domain;

import java.util.Set;
import java.util.UUID;

/**
 * Server-side authority over the movement rules: walls, box pushing, locked gates and victory.
 * The client is never trusted to decide any of them.
 */
@SuppressWarnings("PMD.CommentSize")
public final class MovementEngine {

    private MovementEngine() {
    }

    /**
     * Applies one step of the player, pushing the box when it is in the way.
     * A wall, an invalid push or a locked gate leave everything where it was.
     * @param board the static level
     * @param player the current player cell
     * @param box the current box cell
     * @param unlockedGates the gates already solved by the student
     * @param direction the requested move
     * @return the resulting positions and whether the box reached the goal
     */
    public static MoveResult move(Board board, Cell player, Cell box, Set<UUID> unlockedGates, Direction direction) {
        Cell target = player.step(direction);
        if (board.isSolid(target)) {
            return stay(board, player, box, null);
        }
        if (target.equals(box)) {
            return push(board, player, box, direction);
        }
        UUID gateId = board.gates().get(target);
        if (gateId != null && !unlockedGates.contains(gateId)) {
            return stay(board, player, box, gateId);
        }
        return advance(board, target, box);
    }

    private static MoveResult push(Board board, Cell player, Cell box, Direction direction) {
        Cell beyond = box.step(direction);
        if (board.isSolid(beyond) || board.gates().containsKey(beyond)) {
            return stay(board, player, box, null);
        }
        return advance(board, box, beyond);
    }

    private static MoveResult stay(Board board, Cell player, Cell box, UUID blockingGateId) {
        return new MoveResult(player, box, false, blockingGateId, box.equals(board.goal()));
    }

    private static MoveResult advance(Board board, Cell player, Cell box) {
        return new MoveResult(player, box, true, null, box.equals(board.goal()));
    }
}
