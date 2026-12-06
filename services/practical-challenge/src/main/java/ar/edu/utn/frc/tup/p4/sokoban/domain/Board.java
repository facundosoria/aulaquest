package ar.edu.utn.frc.tup.p4.sokoban.domain;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The static part of a level: grid size, walls, goal and the cell of every gate.
 * @param width number of columns
 * @param height number of rows
 * @param walls the cells nobody can step on
 * @param goal the cell the box must reach
 * @param gates the identifier of the gate placed on each gate cell
 */
@SuppressWarnings("PMD.CommentSize")
public record Board(int width, int height, Set<Cell> walls, Cell goal, Map<Cell, UUID> gates) {

    /**
     * Tells whether a cell is inside the grid.
     * @param cell the cell to check
     * @return whether the cell is inside the grid
     */
    public boolean contains(Cell cell) {
        return cell.row() >= 0 && cell.row() < height && cell.col() >= 0 && cell.col() < width;
    }

    /**
     * Tells whether a cell cannot be entered by the player or the box: a wall or the outside of the grid.
     * @param cell the cell to check
     * @return whether the cell is solid
     */
    public boolean isSolid(Cell cell) {
        return !contains(cell) || walls.contains(cell);
    }
}
