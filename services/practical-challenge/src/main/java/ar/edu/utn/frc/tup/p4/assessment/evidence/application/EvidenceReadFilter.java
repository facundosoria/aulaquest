package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Exact source-envelope drilldown, with unrounded inclusive/exclusive UTC bounds.
 * @param fromTs inclusive server/record timestamp, or null
 * @param toTs exclusive server/record timestamp, or null
 * @param source exact source-envelope predicates
 */
public record EvidenceReadFilter(Instant fromTs, Instant toTs, SourceFilter source) {
    /** Bounds selection count and parsing work. */
    private static final int MAX_EVENT_TYPES = 64;
    /** Maximum length of one event type identifier. */
    private static final int MAX_TYPE_LENGTH = 80;
    /** No additional predicates, retaining the existing timeline behavior. */
    public static final EvidenceReadFilter NONE = new EvidenceReadFilter(null, null, SourceFilter.NONE);

    /** Defaults absent source predicates to the unrestricted selection. */
    public EvidenceReadFilter {
        source = Objects.requireNonNullElse(source, SourceFilter.NONE);
    }

    /** Validates a bounded UTC range and controlled-size source identifiers.
     * @param from inclusive UTC text
     * @param to exclusive UTC text
     * @param source validated source-envelope predicates
     * @return validated predicates
     */
    public static EvidenceReadFilter parse(String from, String to, SourceFilter source) {
        Instant start = timestamp(from);
        Instant end = timestamp(to);
        if ((start == null) != (end == null) || start != null && (!start.isBefore(end)
                || Duration.between(start, end).compareTo(Duration.ofDays(1)) > 0)) {
            throw new IllegalArgumentException("A drilldown requires a UTC range of at most 24 hours");
        }
        return new EvidenceReadFilter(start, end, source);
    }

    /** Returns the exact stream predicate.
     * @return source stream, or null
     */
    public String stream() {
        return source.stream();
    }

    /** Returns the exact origin predicate.
     * @return source origin, or null
     */
    public String origin() {
        return source.origin();
    }

    /** Returns the exact session predicate.
     * @return owning session, or null
     */
    public UUID sessionId() {
        return source.sessionId();
    }

    /** Returns the exact event predicate.
     * @return event identifier, or null
     */
    public UUID eventId() {
        return source.eventId();
    }

    /** Exact source-envelope predicates, independent of a selected time range.
     * @param stream exact source stream, or null
     * @param origin exact source origin, or null
     * @param sessionId exact owning session, or null
     * @param eventId exact event identifier, or null
     */
    public record SourceFilter(String stream, String origin, UUID sessionId, UUID eventId) {
        /** No source-envelope restriction. */
        public static final SourceFilter NONE = new SourceFilter(null, null, null, null);

        /** Parses bounded source identifiers and UUIDs without changing their values.
         * @param stream exact source stream text
         * @param origin exact source origin text
         * @param session owning session text
         * @param event exact event text
         * @return validated predicates
         */
        public static SourceFilter parse(String stream, String origin, String session, String event) {
            return new SourceFilter(identifier(stream), identifier(origin),
                    session == null ? null : UUID.fromString(session), event == null ? null : UUID.fromString(event));
        }
    }

    /** Validates a forward-compatible event type union without SQL fragments.
     * @param value comma-separated types; blank means unfiltered
     * @return sorted distinct types, or null when no type was selected
     */
    public static String normalizeTypes(String value) {
        if (value == null) {
            return null;
        }
        if (value.length() > MAX_EVENT_TYPES * (MAX_TYPE_LENGTH + 1)) {
            throw new IllegalArgumentException("Invalid evidence event type selection");
        }
        if (value.isBlank()) {
            return null;
        }
        List<String> types = Arrays.stream(value.split(",", -1)).map(String::trim).distinct().sorted().toList();
        if (types.size() > MAX_EVENT_TYPES || types.stream().anyMatch(type -> !type.matches("[A-Z][A-Z0-9_]{0,79}"))) {
            throw new IllegalArgumentException("Invalid evidence event type selection");
        }
        return String.join(",", types);
    }

    private static Instant timestamp(String value) {
        if (value == null) {
            return null;
        }
        try {
            OffsetDateTime time = OffsetDateTime.parse(value);
            if (!ZoneOffset.UTC.equals(time.getOffset())) {
                throw new IllegalArgumentException("Use UTC timestamps");
            }
            return time.toInstant();
        } catch (java.time.format.DateTimeParseException exception) {
            throw new IllegalArgumentException("Invalid UTC timestamp", exception);
        }
    }

    private static String identifier(String value) {
        if (value != null && !value.matches("[A-Z][A-Z0-9_]{0,79}")) {
            throw new IllegalArgumentException("Invalid evidence source filter");
        }
        return value;
    }
}
