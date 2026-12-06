package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Orderings of the staff auction history listing. The query value
 * {@code ended_desc} is also accepted as an alias of {@link #FINISHED_DESC}.
 */
public enum AuctionHistorySort {

    /** Most recently ended, closed or cancelled first; default. */
    FINISHED_DESC("finished_desc"),
    /** Most recently updated first. */
    UPDATED_DESC("updated_desc"),
    /** Most recently created first. */
    CREATED_DESC("created_desc");

    /** Query alias for finished_desc. */
    private static final String ENDED_DESC_ALIAS = "ended_desc";

    /** Lookup by wire value and aliases. */
    private static final Map<String, AuctionHistorySort> BY_WIRE;

    static {
        Map<String, AuctionHistorySort> map = new HashMap<>();
        for (AuctionHistorySort sort : values()) {
            map.put(sort.wire(), sort);
        }
        map.put(ENDED_DESC_ALIAS, FINISHED_DESC);
        BY_WIRE = Collections.unmodifiableMap(map);
    }

    /** Query parameter value. */
    private final String value;

    AuctionHistorySort(String text) {
        this.value = text;
    }

    /**
     * Gives the query parameter value of this ordering.
     * @return lower snake_case value
     */
    public String wire() {
        return value;
    }

    /**
     * Resolves a query parameter value, exact and case-sensitive.
     * Accepts {@code ended_desc} as an alias of {@link #FINISHED_DESC}.
     * @param value raw parameter, possibly {@code null}
     * @return the ordering, or empty when the value is unknown
     */
    public static Optional<AuctionHistorySort> fromWire(String value) {
        return Optional.ofNullable(value == null ? null : BY_WIRE.get(value));
    }
}
