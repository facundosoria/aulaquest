package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.TelemetryQueryException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Period;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Bucket;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Range;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** Validates requests before expensive reads and computes fixed UTC-grid, clipped buckets.
 * @param requested original or default range
 * @param applied allowed intersection
 * @param period evidence admission period
 * @param seconds actual resolution
 * @param buckets clipped grid buckets
 */
@SuppressWarnings("PMD.CommentSize")
public record TelemetryWindow(Range requested, Range applied, Range period, int seconds, List<Bucket> buckets) {
    /** Closed bucket catalog, v1. */
    public static final List<Integer> BUCKET_SECONDS = List.of(1, 5, 10, 15, 30, 60, 120, 300, 600);
    /** Largest requested window. */
    private static final Duration MAX_WINDOW = Duration.ofHours(24);
    /** Default window at the historical/live period end. */
    private static final Duration DEFAULT_WINDOW = Duration.ofHours(2);
    /** Maximum fixed UTC buckets, including partial edges. */
    private static final long MAX_BUCKETS = 500;

    /** Parses and validates an explicit range.
     * @param from optional UTC ISO instant
     * @param to optional UTC ISO instant
     * @return parsed range or null
     */
    public static Range validate(String from, String to) {
        if (from == null && to == null) {
            return null;
        }
        try {
            if (from == null || to == null || !from.endsWith("Z") || !to.endsWith("Z")) {
                throw new DateTimeParseException("UTC pair required", "", 0);
            }
            Range range = new Range(Instant.parse(from), Instant.parse(to));
            if (range.fromTs().isAfter(range.toTs())
                    || Duration.between(range.fromTs(), range.toTs()).compareTo(MAX_WINDOW) > 0) {
                throw new TelemetryQueryException(TelemetryQueryException.Code.INVALID_RANGE);
            }
            return range;
        } catch (DateTimeParseException | ArithmeticException exception) {
            throw new TelemetryQueryException(TelemetryQueryException.Code.INVALID_RANGE, exception);
        }
    }

    /** Rejects values outside the closed catalog before querying any source.
     * @param bucket requested bucket seconds, nullable
     */
    public static void validateBucket(Integer bucket) {
        if (bucket != null && !BUCKET_SECONDS.contains(bucket)) {
            throw new TelemetryQueryException(TelemetryQueryException.Code.INVALID_BUCKET);
        }
    }

    /** Resolves an authorized window.
     * @param explicit explicit validated request, nullable
     * @param bucket validated bucket seconds, nullable
     * @param facts owned attempt period
     * @param now snapshot observation time
     * @param grace existing flush grace
     * @return clipped range, anchored defaults and truthful partial buckets
     */
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    public static TelemetryWindow resolve(Range explicit, Integer bucket, Period facts, Instant now, Duration grace) {
        Instant close = facts.submittedAt();
        if (facts.deadline() != null && (close == null || facts.deadline().isBefore(close))) {
            close = facts.deadline();
        }
        Instant end = close == null ? now : earlier(now, close.plus(grace));
        end = later(facts.createdAt(), end);
        Range period = new Range(facts.createdAt(), end);
        Range requested = explicit == null
                ? new Range(later(period.fromTs(), end.minus(DEFAULT_WINDOW)), end) : explicit;
        Instant appliedFrom = later(period.fromTs(), requested.fromTs());
        Instant appliedTo = earlier(period.toTs(), requested.toTs());
        if (!appliedFrom.isBefore(appliedTo)) {
            Instant emptyAt = earlier(period.toTs(), later(period.fromTs(), requested.fromTs()));
            appliedFrom = emptyAt;
            appliedTo = emptyAt;
        }
        Range applied = new Range(appliedFrom, appliedTo);
        int seconds = bucket == null ? BUCKET_SECONDS.stream().filter(value -> count(applied, value) <= MAX_BUCKETS)
                .findFirst().orElseThrow(() -> new TelemetryQueryException(TelemetryQueryException.Code.INVALID_BUCKET))
                : bucket;
        if (count(applied, seconds) > MAX_BUCKETS) {
            throw new TelemetryQueryException(TelemetryQueryException.Code.INVALID_BUCKET);
        }
        List<Bucket> buckets = new ArrayList<>();
        if (!applied.empty()) {
            Instant grid = grid(applied.fromTs(), seconds);
            while (grid.isBefore(applied.toTs())) {
                Instant next = grid.plusSeconds(seconds);
                Instant from = later(grid, applied.fromTs());
                Instant to = earlier(next, applied.toTs());
                buckets.add(new Bucket(from, to, !from.equals(grid) || !to.equals(next)));
                grid = next;
            }
        }
        return new TelemetryWindow(requested, applied, period, seconds, List.copyOf(buckets));
    }

    private static long count(Range range, int seconds) {
        if (range.empty()) {
            return 0;
        }
        long first = Math.floorDiv(range.fromTs().getEpochSecond(), seconds);
        Instant last = range.toTs().minusNanos(1);
        return Math.floorDiv(last.getEpochSecond(), seconds) - first + 1;
    }

    /** Aligns an instant to the UTC grid.
     * @param timestamp instant to align
     * @param seconds grid resolution
     * @return the fixed UTC grid start, independent of requested zoom
     */
    public static Instant grid(Instant timestamp, int seconds) {
        return Instant.ofEpochSecond(Math.floorDiv(timestamp.getEpochSecond(), seconds) * seconds);
    }

    /** Selects the earlier instant.
     * @param first first instant
     * @param second second instant
     * @return the earlier instant
     */
    public static Instant earlier(Instant first, Instant second) {
        return first.isBefore(second) ? first : second;
    }

    /** Selects the later instant.
     * @param first first instant
     * @param second second instant
     * @return the later instant
     */
    public static Instant later(Instant first, Instant second) {
        return first.isAfter(second) ? first : second;
    }
}
