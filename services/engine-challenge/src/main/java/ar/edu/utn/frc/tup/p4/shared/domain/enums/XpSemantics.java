package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * How a challenge version interprets its configured {@code xp}.
 * The marker travels with the definition, so a pinned attempt keeps its rule.
 */
public enum XpSemantics {
    /** The maximum comes from frozen PAR-01 difficulty or PAR-02 LLM complexity.
     * The historical wire value is retained; awards are proportional, not flat.
     */
    FLAT,
    /** The maximum comes from configured {@code xp}.
     * The proportional reward rule is shared with FLAT.
     */
    MAX_PROPORTIONAL;

    /**
     * Semantics written by the current authoring rules for a new version.
     * @param xp configured experience of the version, or null when it is absent
     * @return MAX_PROPORTIONAL when xp is configured, FLAT otherwise
     */
    public static XpSemantics forNewVersion(Integer xp) {
        return xp == null ? FLAT : MAX_PROPORTIONAL;
    }

    /**
     * Semantics read from a stored marker, where absence means the historical rule.
     * @param stored stored marker, or null on rows written before the marker existed
     * @return the stored semantics, or FLAT when absent
     */
    public static XpSemantics fromStored(XpSemantics stored) {
        return stored == null ? FLAT : stored;
    }
}
