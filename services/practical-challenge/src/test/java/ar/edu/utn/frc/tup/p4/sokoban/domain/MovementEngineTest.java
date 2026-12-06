package ar.edu.utn.frc.tup.p4.sokoban.domain;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MovementEngineTest {

    private static final UUID GATE = UUID.fromString("00000000-0000-0000-0000-000000000001");

    /**
     * 6x5 grid, wall at (2,1), goal at (1,5), a gate at (3,3).
     */
    private final Board board = new Board(6, 5, Set.of(new Cell(2, 1)), new Cell(1, 5),
            Map.of(new Cell(3, 3), GATE));

    @Test
    void freeCellMovesThePlayer() {
        MoveResult result = MovementEngine.move(board, new Cell(1, 1), new Cell(1, 3), Set.of(), Direction.UP);

        assertTrue(result.moved());
        assertEquals(new Cell(0, 1), result.player());
        assertEquals(new Cell(1, 3), result.box());
        assertNull(result.blockingGateId());
        assertFalse(result.solved());
    }

    @Test
    void wallBlocksWithoutError() {
        MoveResult result = MovementEngine.move(board, new Cell(1, 1), new Cell(1, 3), Set.of(), Direction.DOWN);

        assertFalse(result.moved());
        assertEquals(new Cell(1, 1), result.player());
        assertNull(result.blockingGateId());
    }

    @Test
    void theGridBorderBehavesAsAWall() {
        MoveResult result = MovementEngine.move(board, new Cell(0, 0), new Cell(1, 3), Set.of(), Direction.LEFT);

        assertFalse(result.moved());
        assertEquals(new Cell(0, 0), result.player());
    }

    @Test
    void validPushMovesPlayerAndBox() {
        MoveResult result = MovementEngine.move(board, new Cell(1, 2), new Cell(1, 3), Set.of(), Direction.RIGHT);

        assertTrue(result.moved());
        assertEquals(new Cell(1, 3), result.player());
        assertEquals(new Cell(1, 4), result.box());
    }

    @Test
    void pushIntoAWallMovesNothing() {
        MoveResult result = MovementEngine.move(board, new Cell(2, 3), new Cell(2, 2), Set.of(), Direction.LEFT);

        assertFalse(result.moved());
        assertEquals(new Cell(2, 3), result.player());
        assertEquals(new Cell(2, 2), result.box());
    }

    @Test
    void pushIntoTheBorderMovesNothing() {
        MoveResult result = MovementEngine.move(board, new Cell(1, 4), new Cell(1, 5), Set.of(), Direction.RIGHT);

        assertFalse(result.moved());
        assertEquals(new Cell(1, 4), result.player());
        assertEquals(new Cell(1, 5), result.box());
    }

    @Test
    void pushIntoALockedGateMovesNothing() {
        MoveResult result = MovementEngine.move(board, new Cell(1, 3), new Cell(2, 3), Set.of(), Direction.DOWN);

        assertFalse(result.moved());
        assertEquals(new Cell(1, 3), result.player());
        assertEquals(new Cell(2, 3), result.box());
        assertNull(result.blockingGateId());
    }

    @Test
    void pushIntoAnUnlockedGateIsStillRefused() {
        MoveResult result = MovementEngine.move(board, new Cell(1, 3), new Cell(2, 3), Set.of(GATE),
                Direction.DOWN);

        assertFalse(result.moved());
        assertEquals(new Cell(2, 3), result.box());
    }

    @Test
    void lockedGateBlocksThePlayerAndIsReported() {
        MoveResult result = MovementEngine.move(board, new Cell(2, 3), new Cell(1, 3), Set.of(), Direction.DOWN);

        assertFalse(result.moved());
        assertEquals(new Cell(2, 3), result.player());
        assertEquals(GATE, result.blockingGateId());
    }

    @Test
    void unlockedGateLetsThePlayerThrough() {
        MoveResult result = MovementEngine.move(board, new Cell(2, 3), new Cell(1, 3), Set.of(GATE),
                Direction.DOWN);

        assertTrue(result.moved());
        assertEquals(new Cell(3, 3), result.player());
        assertNull(result.blockingGateId());
    }

    @Test
    void boxOnTheGoalSolvesTheLevel() {
        MoveResult result = MovementEngine.move(board, new Cell(1, 3), new Cell(1, 4), Set.of(), Direction.RIGHT);

        assertTrue(result.moved());
        assertEquals(new Cell(1, 5), result.box());
        assertTrue(result.solved());
    }

    @Test
    void anotherCellIsNotAWin() {
        MoveResult result = MovementEngine.move(board, new Cell(1, 2), new Cell(1, 3), Set.of(), Direction.RIGHT);

        assertFalse(result.solved());
    }

    @Test
    void directionParsingIsStrictAboutTheFourMoves() {
        assertEquals(Direction.UP, Direction.parse("up").orElseThrow());
        assertEquals(Direction.LEFT, Direction.parse(" LEFT ").orElseThrow());
        assertTrue(Direction.parse("diagonal").isEmpty());
        assertTrue(Direction.parse(null).isEmpty());
        assertEquals(1, Direction.DOWN.rowDelta());
        assertEquals(-1, Direction.LEFT.colDelta());
    }
}
