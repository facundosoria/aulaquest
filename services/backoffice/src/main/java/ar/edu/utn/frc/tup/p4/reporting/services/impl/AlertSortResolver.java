package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns the {@code sort} parameter of the alert histories into the query order.
 * The field names are the ones of the wire, not of the entity. The instant of the
 * row and its id close the order, so rows never swap places between pages.
 * {@code indicator} and {@code status} order by the stored enum code, not by the
 * translated label.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class AlertSortResolver {

    /** Entity attribute holding the instant an alert was triggered. */
    private static final String TRIGGERED_AT = "triggeredAt";

    /** Entity attribute holding the instant a manual alert was created. */
    private static final String CREATED_AT = "createdAt";

    /** Entity attribute holding the technical identifier. */
    private static final String ID = "id";

    /** Wire field of the instant an alert was notified, the only nullable one. */
    private static final String NOTIFIED_AT = "notified_at";

    /** Current order of the threshold alert history: status, then newest first. */
    public static final Sort ALERTS_DEFAULT = Sort.by(
            Sort.Order.asc("status"), Sort.Order.desc(TRIGGERED_AT), Sort.Order.desc(ID));

    /** Current order of the manual alert history: newest first. */
    public static final Sort MANUAL_DEFAULT = Sort.by(Sort.Order.desc(CREATED_AT), Sort.Order.desc(ID));

    /** Entity attribute behind each wire field of the threshold alert history. */
    private static final Map<String, String> ALERT_ATTRIBUTES = Map.of(
            "indicator", "indicator",
            "status", "status",
            "current_value", "currentValue",
            "triggered_at", TRIGGERED_AT,
            NOTIFIED_AT, "notifiedAt");

    /** Entity attribute behind each wire field of the manual alert history. */
    private static final Map<String, String> MANUAL_ATTRIBUTES = Map.of(
            "title", "title",
            "notices_count", "noticesCount",
            "created_at", CREATED_AT);

    /**
     * Resolves the sort of GET /reports/alerts/page.
     *
     * @param sort field and optional direction, or null or blank for the current order
     * @return the order of the query
     */
    public static Sort resolveAlerts(final String sort) {
        return resolve(sort, ALERT_ATTRIBUTES, ALERTS_DEFAULT, TRIGGERED_AT);
    }

    /**
     * Resolves the sort of GET /reports/alerts/manual/page.
     *
     * @param sort field and optional direction, or null or blank for the current order
     * @return the order of the query
     */
    public static Sort resolveManual(final String sort) {
        return resolve(sort, MANUAL_ATTRIBUTES, MANUAL_DEFAULT, CREATED_AT);
    }

    /**
     * Builds the requested order, then the tie-break of the history.
     * @param sort field and optional direction
     * @param attributes entity attribute of each wire field
     * @param fallback order used without a sort
     * @param instant row instant attribute, not repeated as tie-break
     * @return the order of the query
     */
    private static Sort resolve(final String sort, final Map<String, String> attributes, final Sort fallback,
                                final String instant) {
        if (!StringUtils.hasText(sort)) {
            return fallback;
        }
        final String[] parts = sort.trim().split(",", 2);
        final String field = parts[0].toLowerCase(Locale.ROOT);
        final String attribute = attributes.get(field);
        if (attribute == null) {
            return fallback;
        }
        final boolean descending = parts.length > 1 && "desc".equalsIgnoreCase(parts[1]);
        Sort.Order requested = descending ? Sort.Order.desc(attribute) : Sort.Order.asc(attribute);
        if (NOTIFIED_AT.equals(field)) {
            // PostgreSQL's order, as the table shows it: never notified rows
            // last ascending, first descending. Explicit, not left to the database.
            requested = descending ? requested.nullsFirst() : requested.nullsLast();
        }
        final List<Sort.Order> orders = new ArrayList<>();
        orders.add(requested);
        if (!instant.equals(attribute)) {
            orders.add(Sort.Order.desc(instant));
        }
        orders.add(Sort.Order.desc(ID));
        return Sort.by(orders);
    }
}
