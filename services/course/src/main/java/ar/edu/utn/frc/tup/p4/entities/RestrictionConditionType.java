package ar.edu.utn.frc.tup.p4.entities;

/** Condition kinds supported by the restriction configuration MVP. */
public enum RestrictionConditionType {
    /** Inclusive opening and/or exclusive closing instant. */
    DATE,
    /** Active membership in a cohort group. */
    GROUP,
    /** Completion of every active activity in another section. */
    SECTION_COMPLETED
}
