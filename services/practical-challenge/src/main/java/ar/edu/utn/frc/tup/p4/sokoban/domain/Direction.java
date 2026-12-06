package ar.edu.utn.frc.tup.p4.sokoban.domain;

import java.util.Locale;
import java.util.Optional;

/**
 * The four moves accepted from the client, with their wire spelling.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public enum Direction {

    /** Towards the first row. */
    UP("up", -1, 0),

    /** Towards the last row. */
    DOWN("down", 1, 0),

    /** Towards the first column. */
    LEFT("left", 0, -1),

    /** Towards the last column. */
    RIGHT("right", 0, 1);

    /** Spelling used on the wire and stored with the player facing. */
    private final String wireName;

    /** Row increment of one step. */
    private final int rowDelta;

    /** Column increment of one step. */
    private final int colDelta;

    Direction(String name, int rows, int cols) {
        this.wireName = name;
        this.rowDelta = rows;
        this.colDelta = cols;
    }

    /**
     * Parses the wire spelling, which is case-insensitive.
     * @param value the text received from the client, may be {@code null}
     * @return the direction, or empty when the text is not one of the four moves
     */
    public static Optional<Direction> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        for (Direction direction : values()) {
            if (direction.wireName.equals(normalized)) {
                return Optional.of(direction);
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the spelling used on the wire.
     * @return the lowercase name of the direction
     */
    public String wireName() {
        return wireName;
    }

    /**
     * Returns the row increment of one step.
     * @return -1, 0 or 1
     */
    public int rowDelta() {
        return rowDelta;
    }

    /**
     * Returns the column increment of one step.
     * @return -1, 0 or 1
     */
    public int colDelta() {
        return colDelta;
    }
}
