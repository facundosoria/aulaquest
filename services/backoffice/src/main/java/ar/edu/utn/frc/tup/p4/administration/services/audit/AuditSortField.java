package ar.edu.utn.frc.tup.p4.administration.services.audit;

import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;

import java.util.Locale;

/** Supported public audit orders and their persisted attributes. */
@Getter
@RequiredArgsConstructor
public enum AuditSortField {
    /** Time of the action. */
    OCCURRED_AT("occurredAt"),
    /** Stable entity key. */
    ENTITY_KEY("entityKey"),
    /** Historical entity label, ignoring case. */
    ENTITY_NAME("entityLabel"),
    /** Historical actor name, ignoring case and with nulls last. */
    ACTOR_NAME("actorName"),
    /** Event type. */
    EVENT_TYPE("eventType"),
    /** Entity type. */
    ENTITY_TYPE("entityType");

    /** Persisted Java attribute. */
    private final String attribute;

    /** Parses and validates a public order.
     * @param sort field and optional direction
     * @return requested field, or occurred_at by default
     */
    public static AuditSortField field(String sort) {
        if (!StringUtils.hasText(sort)) {
            return OCCURRED_AT;
        }
        if (!sort.matches(AuditQueryDto.SORT_PATTERN)) {
            throw new IllegalArgumentException("Invalid audit sort: " + sort);
        }
        return valueOf(sort.split(",")[0].toUpperCase(Locale.ROOT));
    }

    /** Parses the order direction.
     * @param sort field and optional direction
     * @return true for desc or the omitted default order
     */
    public static boolean isDescending(String sort) {
        field(sort);
        return !StringUtils.hasText(sort)
                || sort.toLowerCase(Locale.ROOT).endsWith(",desc");
    }
}
