package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Orderings of the course catalog listings (storefront and management). */
public enum CatalogSort {

    /** Newest offer first. */
    RECENT("recent"),
    /** Most units sold first; management only. */
    SOLD("sold"),

    /** Storefront "Destacados": most purchased first, the storefront default. */
    FEATURED("featured"),
    /** Cheapest first. */
    PRICE_ASC("price_asc"),
    /** Most expensive first. */
    PRICE_DESC("price_desc"),
    /** Alphabetical by offer name. */
    NAME("name");

    /** Lookup by wire value. */
    private static final Map<String, CatalogSort> BY_WIRE = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(CatalogSort::wire, Function.identity()));

    /** Query parameter value. */
    private final String value;

    CatalogSort(String text) {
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
    public static Optional<CatalogSort> fromWire(String value) {
        return Optional.ofNullable(value == null ? null : BY_WIRE.get(value));
    }
}
