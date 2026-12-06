package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Orderings of the staff draft listing (US-8394 T02). */
public enum AuctionDraftSort {

    /** Scheduled by nearest start, then drafts by latest update; default. */
    SCHEDULE("schedule"),
    /** Most recently updated first. */
    UPDATED_DESC("updated_desc"),
    /** Most recently created first. */
    CREATED_DESC("created_desc");

    /** Lookup by wire value. */
    private static final Map<String, AuctionDraftSort> BY_WIRE = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(AuctionDraftSort::wire, Function.identity()));

    /** Query parameter value. */
    private final String value;

    AuctionDraftSort(String text) {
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
     * @param value raw parameter, possibly {@code null}
     * @return the ordering, or empty when the value is unknown
     */
    public static Optional<AuctionDraftSort> fromWire(String value) {
        return Optional.ofNullable(value == null ? null : BY_WIRE.get(value));
    }
}
