package ar.edu.utn.frc.tup.p4.criteria.model;

import java.util.Arrays;
import java.util.Optional;

/**
 * How much a criterion weighs inside the criteria block, in three levels the
 * back normalizes into percentages. An exact weight can replace it.
 */
@SuppressWarnings("PMD.AvoidFieldNameMatchingMethodName")
public enum Importance {

    /** Counts once. */
    LOW(1),

    /** Counts twice. */
    MEDIUM(2),

    /** Counts three times. */
    HIGH(3);

    /** Relative value of the level. */
    private final int level;

    Importance(int relativeValue) {
        this.level = relativeValue;
    }

    /**
     * Relative value of the level, used to share the block.
     * @return 1, 2 or 3
     */
    public int level() {
        return level;
    }

    /**
     * Finds a level by its wire name.
     * @param name the name, exactly as in the catalog
     * @return the level, or empty if the name is unknown
     */
    public static Optional<Importance> find(String name) {
        return Arrays.stream(values()).filter(value -> value.name().equals(name)).findFirst();
    }
}
