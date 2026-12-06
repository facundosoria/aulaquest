package ar.edu.utn.frc.tup.p4.sokoban.domain;

import java.util.List;

/**
 * A structurally valid level as authored by a professor.
 *
 * <p>Known limitation, by design: only the structure is validated (coordinates in range, nothing overlapping,
 * compilable patterns). Whether the level can actually be solved, for example a gate sealing the only path to the
 * box, is not verified.
 * @param width number of columns
 * @param height number of rows
 * @param walls the wall cells
 * @param playerStart the initial player cell
 * @param boxStart the initial box cell
 * @param goal the cell the box must reach
 * @param gates the gates of the level
 */
@SuppressWarnings("PMD.CommentSize")
public record LevelDefinition(int width, int height, List<Cell> walls, Cell playerStart, Cell boxStart, Cell goal,
        List<GateDefinition> gates) {
}
