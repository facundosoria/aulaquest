package ar.edu.utn.frc.tup.p4.reporting.dtos.contracts;

/** Data freshness of a source theme as shown on its contract card (S8, HU10). */
public enum FreshnessStatus {

    /** The last event is within the PAR-23 threshold. */
    FRESH,

    /** The last event is older than the PAR-23 threshold. */
    STALE,

    /** The theme has a data mechanism but no event arrived yet. */
    NO_EVENTS,

    /** The theme sends no event (NONE or REST), freshness does not apply. */
    NOT_APPLICABLE
}
