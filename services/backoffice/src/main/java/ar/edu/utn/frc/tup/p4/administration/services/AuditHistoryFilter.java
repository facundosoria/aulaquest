package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.administration.dtos.identity.AuditQueryDto;
import lombok.Value;
import lombok.experimental.Accessors;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Immutable, normalized filters shared with audit export callers. */
@Value
@Accessors(fluent = true)
public class AuditHistoryFilter {

    /** No optional narrowing; organization remains mandatory. */
    public static final AuditHistoryFilter NONE =
            of(new AuditQueryDto());

    /** Exact entity key. */
    private final String resource;
    /** Exact actor identifier. */
    private final String actorId;
    /** Accepted event types; empty means all. */
    private final Set<String> eventTypes;
    /** Accepted entity types; empty means all. */
    private final Set<String> entityTypes;
    /** Optional course identifier. */
    private final UUID courseId;
    /** Literal, case-insensitive search text. */
    private final String text;
    /** Inclusive start instant. */
    private final Instant from;
    /** Inclusive end instant. */
    private final Instant to;
    /** Event types left out; empty leaves none out. */
    private final Set<String> excludedEventTypes;

    /** Normalizes optional filters from the HTTP query.
     * @param query optional query, with null meaning no narrowing
     * @return immutable normalized filter
     */
    public static AuditHistoryFilter of(AuditQueryDto query) {
        AuditQueryDto effective = query == null ? new AuditQueryDto() : query;
        return new AuditHistoryFilter(textOrNull(effective.getResource()),
                textOrNull(effective.getActorId()), normalizeTypes(effective.getEventType()),
                normalizeTypes(effective.getEntityType()), effective.getCourseId(),
                textOrNull(effective.getQ()), effective.getFrom(), effective.getTo(), Set.of());
    }

    /** The same filters, also leaving out the entries of an event type.
     * @param eventType event type to leave out
     * @return a copy that excludes it, in the query itself
     */
    public AuditHistoryFilter excluding(final String eventType) {
        final Set<String> excluded = new HashSet<>(excludedEventTypes);
        excluded.add(eventType);
        return new AuditHistoryFilter(resource, actorId, eventTypes, entityTypes, courseId, text, from, to,
                Set.copyOf(excluded));
    }

    /** @param resource entity key
     * @param actorId actor identifier
     * @param eventTypes requested event types
     * @param from inclusive start
     * @param to inclusive end
     * @return normalized legacy export filter */
    public static AuditHistoryFilter of(String resource, String actorId,
            List<String> eventTypes, Instant from, Instant to) {
        return of(AuditQueryDto.builder().resource(resource).actorId(actorId)
                .eventType(eventTypes).from(from).to(to).build());
    }

    /** Normalizes type lists.
     * @param values raw values
     * @return immutable nonblank types
     */
    private static Set<String> normalizeTypes(List<String> values) {
        return values == null ? Set.of() : values.stream()
                .filter(StringUtils::hasText)
                .flatMap(value -> Arrays.stream(value.split(",")))
                .map(String::trim).filter(StringUtils::hasText)
                .collect(Collectors.toUnmodifiableSet());
    }

    /** Normalizes optional text.
     * @param value raw value
     * @return trimmed text or null
     */
    private static String textOrNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
