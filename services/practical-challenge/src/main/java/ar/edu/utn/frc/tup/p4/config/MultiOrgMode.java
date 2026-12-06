package ar.edu.utn.frc.tup.p4.config;

/** Staged activation of organization isolation, bound from {@code MULTI_ORG_MODE}. */
public enum MultiOrgMode {

    /** Organization checks are not applied. */
    OFF,

    /** Organization checks are computed and logged, never enforced. */
    SHADOW,

    /** Organization checks are enforced. */
    ON
}
