package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Kind of prize a chest can give (DEC-031). Phase 1 only admits {@link #ITEM}
 * (DEC-035); the schema rejects the other kinds until phase 2 widens it.
 */
public enum ChestRewardKind {

    /**
     * Copy of a course offer configuration (equipment or life).
     */
    ITEM,

    /**
     * Amount of coins credited by Accounting (phase 2, DEC-034).
     */
    COINS,

    /**
     * Amount of XP credited by Roadmap (phase 2, DEC-033).
     */
    XP
}
