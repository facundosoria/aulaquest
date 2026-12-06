package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Rarity of a chest prize (DEC-031, DEC-032). The draw first picks a rarity by
 * the chest weights and then a prize within it.
 */
public enum ChestRarity {

    /**
     * Most frequent prizes; default weight 60.
     */
    COMMON,

    /**
     * Default weight 25.
     */
    RARE,

    /**
     * Default weight 12.
     */
    EPIC,

    /**
     * Least frequent prizes; default weight 3.
     */
    LEGENDARY
}
