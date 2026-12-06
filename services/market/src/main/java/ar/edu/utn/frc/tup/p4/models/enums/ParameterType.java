package ar.edu.utn.frc.tup.p4.models.enums;

/**
 * Enumeration of value kinds a configurable base template parameter accepts.
 */
public enum ParameterType {

    /**
     * Whole number, such as a coin price or a number of charges.
     */
    INTEGER,

    /**
     * Decimal number, such as a reward multiplier.
     */
    DECIMAL,

    /**
     * One value out of a closed list of allowed values.
     */
    ENUM,

    /** Boolean value, such as whether an item is allowed in exams. */
    BOOLEAN
}
