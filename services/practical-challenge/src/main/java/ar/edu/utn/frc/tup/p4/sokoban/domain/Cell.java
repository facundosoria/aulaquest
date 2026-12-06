package ar.edu.utn.frc.tup.p4.sokoban.domain;

/**
 * A zero-based position in the level grid.
 * @param row the row, growing downwards
 * @param col the column, growing to the right
 */
@SuppressWarnings("PMD.CommentSize")
public record Cell(int row, int col) {

    /**
     * Returns the neighbouring cell in a direction. The result may be outside the grid.
     * @param direction the direction to move to
     * @return the neighbouring cell
     */
    public Cell step(Direction direction) {
        return new Cell(row + direction.rowDelta(), col + direction.colDelta());
    }
}
