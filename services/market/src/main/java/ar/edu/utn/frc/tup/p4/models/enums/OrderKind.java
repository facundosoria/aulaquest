package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Discriminates between a direct catalog offer purchase and
 * a random chest draw purchase (US-12004 T01 / Task #12016).
 */
public enum OrderKind {

    /**
     * Direct purchase of a specific course catalog offer.
     */
    DIRECT,

    /**
     * Purchase of a course chest that draws a random item prize.
     */
    CHEST
}
