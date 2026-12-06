package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Repeatable {@code order_ref} query filter shared by the student order
 * listing and the course sales history (issue #437): Accounting's front asks
 * Market only for the orders of one page of movements instead of reading
 * every page.
 */
public final class OrderRefFilter {

    /** Wire name of the query parameter. */
    public static final String PARAMETER = "order_ref";

    /** Most distinct references accepted in one request, the largest page size. */
    public static final int MAX_VALUES = 100;

    /** Message of a request with too many references. */
    private static final String TOO_MANY = "Se aceptan hasta " + MAX_VALUES + " valores de order_ref por pedido.";

    /** Utility class. */
    private OrderRefFilter() {
    }

    /**
     * Normalizes the requested references: drops blanks (an empty
     * {@code order_ref=} is no filter, as before) and repeats, keeping the
     * request order, and rejects more than {@link #MAX_VALUES} distinct values.
     *
     * @param orderRefs references as bound from the query string, may be null
     * @return the distinct references, empty when there is no filter
     * @throws InvalidRequestException when more than {@link #MAX_VALUES}
     *     distinct references are requested
     */
    public static Set<UUID> normalize(Collection<UUID> orderRefs) {
        if (orderRefs == null || orderRefs.isEmpty()) {
            return Set.of();
        }
        Set<UUID> distinct = new LinkedHashSet<>();
        orderRefs.stream().filter(Objects::nonNull).forEach(distinct::add);
        if (distinct.size() > MAX_VALUES) {
            throw new InvalidRequestException(PARAMETER, TOO_MANY, MarketErrorCode.VALIDATION_OUT_OF_RANGE,
                    MarketException.params("max", MAX_VALUES));
        }
        return distinct;
    }
}
