package ar.edu.utn.frc.tup.p4.criteria.model;

/**
 * Type of a parameter of a criterion.
 */
public enum ParamType {

    /** Whole number between the minimum and the maximum. */
    INTEGER,

    /** Decimal number between the minimum and the maximum. */
    DECIMAL,

    /** True or false. */
    BOOLEAN,

    /** Text whose length is between the minimum and the maximum. */
    TEXT,

    /** List of texts; the minimum and the maximum bound the number of items. */
    TEXT_LIST
}
