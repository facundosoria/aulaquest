package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Gap;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Session;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Transition;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.ContextEvent;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Marker;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Range;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Reference;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Span;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.SortedSet;

/** Observed temporal state. Missing facts stay UNKNOWN; capture resumption is not gap reconciliation. */
@SuppressWarnings("PMD.CommentSize")
public final class TelemetryStateProjection {
    /** Explicit absence of a verifiable state. */
    private static final String UNKNOWN = "UNKNOWN";
    /** Explicit lifecycle closure on any state axis. */
    private static final String CLOSED = "CLOSED";
    /** Lifecycle is distinct from connection liveness. */
    private static final String LIFECYCLE = "LIFECYCLE";
    /** Connection liveness axis. */
    private static final String LIVENESS = "LIVENESS";
    /** Capture axis. */
    private static final String CAPTURE = "CAPTURE";
    /** Closed capture-health event prefix. */
    private static final String CAPTURE_PREFIX = "CAPTURE_";
    /** Authoritative server observation stream. */
    private static final String SERVER = "SERVER";
    /** Deterministic tie-break shared by carry-in and in-window transitions. */
    private static final Comparator<Transition> ORDER = Comparator.comparing(Transition::at)
            .thenComparingLong(Transition::seq).thenComparing(Transition::stream).thenComparing(Transition::id);

    /** Utility with no mutable or injectable state. */
    private TelemetryStateProjection() { }

    /** Reconstructs only observed state, retaining unknown regions.
     * @param sessions bounded session metadata
     * @param facts complete bounded transition facts
     * @param gaps known discontinuities
     * @param range applied interval
     * @return separate lifecycle, liveness and per-component CLIENT capture spans
     */
    public static List<Span> spans(List<Session> sessions, List<Transition> facts, List<Gap> gaps, Range range) {
        List<Span> result = new ArrayList<>();
        if (range.empty()) {
            return result;
        }
        for (Session session : sessions) {
            List<Transition> own = facts.stream().filter(fact -> fact.sessionId().equals(session.id()))
                    .sorted(ORDER).toList();
            projectAxis(result, session, own, gaps, range, LIFECYCLE, null);
            projectAxis(result, session, own, gaps, range, LIVENESS, null);
            own.stream().filter(fact -> fact.type().startsWith(CAPTURE_PREFIX))
                    .map(fact -> fact.erased() || fact.component() == null ? UNKNOWN : fact.component())
                    .distinct().sorted().forEach(component ->
                        projectAxis(result, session, own, gaps, range, CAPTURE, component));
        }
        return result;
    }

    // Every bounded state interval owns an immutable output object; reusing one would corrupt the history.
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    private static void projectAxis(List<Span> result, Session session, List<Transition> own, List<Gap> gaps,
            Range range, String axis, String component) {
        Instant from = TelemetryWindow.later(range.fromTs(), session.createdAt());
        Instant to = range.toTs();
        if (!from.isBefore(to)) {
            return;
        }
        List<Transition> relevant = own.stream().filter(fact -> relevant(fact, axis, component)).toList();
        SortedSet<Instant> cuts = new TreeSet<>();
        cuts.add(from);
        cuts.add(to);
        relevant.stream().map(Transition::at).filter(at -> at.isAfter(from) && at.isBefore(to)).forEach(cuts::add);
        own.stream().filter(TelemetryStateProjection::closure).map(Transition::at)
                .filter(at -> at.isAfter(from) && at.isBefore(to)).forEach(cuts::add);
        if (session.endedAt() != null && session.endedAt().isAfter(from) && session.endedAt().isBefore(to)) {
            cuts.add(session.endedAt());
        }
        List<Gap> timedGaps = gaps.stream().filter(gap -> gap.sessionId().equals(session.id())
                && "HEARTBEAT_GAP".equals(gap.kind()) && gap.from() != null && gap.to() != null).toList();
        if (LIVENESS.equals(axis)) {
            timedGaps.stream().flatMap(gap -> List.of(gap.from(), gap.to()).stream())
                    .filter(at -> at.isAfter(from) && at.isBefore(to)).forEach(cuts::add);
        }
        List<Instant> boundaries = List.copyOf(cuts);
        for (int index = 0; index < boundaries.size() - 1; index++) {
            Instant start = boundaries.get(index);
            Transition previous = relevant.stream().filter(fact -> !fact.at().isAfter(start))
                    .reduce((first, last) -> last).orElse(null);
            Transition next = relevant.stream().filter(fact -> fact.at().isAfter(start)).findFirst().orElse(null);
            Observation observation = observation(session, own, timedGaps, previous, axis, start);
            result.add(new Span(session.id(), axis, component, observation.state(), start, boundaries.get(index + 1),
                    previous == null || previous.erased() ? null : previous.id(), observation.precision(),
                    reference(previous), reference(next)));
        }
    }

    private static Observation observation(Session session, List<Transition> own, List<Gap> timedGaps,
            Transition previous, String axis, Instant start) {
        String observed = previous == null ? UNKNOWN : state(previous, axis);
        boolean metadataClosed = session.endedAt() != null && !session.endedAt().isAfter(start);
        boolean closed = metadataClosed || own.stream().anyMatch(fact -> closure(fact) && !fact.at().isAfter(start));
        if (closed && !LIFECYCLE.equals(axis)) {
            return new Observation(CLOSED, "METADATA_OR_OBSERVED_CLOSURE");
        }
        if (LIFECYCLE.equals(axis) && metadataClosed && !isClosedState(observed)) {
            return new Observation(CLOSED, "METADATA_CLOSURE");
        }
        if (LIVENESS.equals(axis) && unknownSignalGap(timedGaps, previous, start)) {
            return new Observation(UNKNOWN, "SIGNAL_GAP");
        }
        return new Observation(observed, previous == null ? UNKNOWN : "OBSERVED");
    }

    private static boolean unknownSignalGap(List<Gap> gaps, Transition previous, Instant at) {
        return gaps.stream().anyMatch(gap -> !at.isBefore(gap.from()) && (at.isBefore(gap.to())
                || previous == null || previous.at().isBefore(gap.to())));
    }

    private static boolean relevant(Transition fact, String axis, String component) {
        return switch (axis) {
            case LIFECYCLE -> SERVER.equals(fact.stream()) && (closure(fact)
                    || "SESSION_STARTED".equals(fact.type()));
            case LIVENESS -> SERVER.equals(fact.stream()) && (closure(fact)
                    || "SESSION_STATE_CHANGED".equals(fact.type()));
            default -> "CLIENT".equals(fact.stream()) && fact.type().startsWith(CAPTURE_PREFIX)
                    && (fact.erased() || fact.component() == null || Objects.equals(component, fact.component()));
        };
    }

    private static String state(Transition fact, String axis) {
        if (fact.erased()) {
            return UNKNOWN;
        }
        if (LIVENESS.equals(axis)) {
            return closure(fact) ? CLOSED : fact.liveness() == null ? UNKNOWN : fact.liveness();
        }
        return switch (fact.type()) {
            case "SESSION_STARTED" -> "ACTIVE";
            case "SESSION_ENDED" -> "ENDED";
            case "SESSION_REVOKED" -> "REVOKED";
            case "CAPTURE_INTERRUPTED" -> fact.component() == null ? UNKNOWN : "INTERRUPTED_REPORTED";
            case "CAPTURE_RESUMED" -> fact.component() == null ? UNKNOWN : "AVAILABLE_REPORTED";
            default -> UNKNOWN;
        };
    }

    private static boolean isClosedState(String state) {
        return List.of("ENDED", "REVOKED", CLOSED).contains(state);
    }

    private static boolean closure(Transition fact) {
        // SESSION_SUPERSEDED is a notice on the replacement; the old session receives SESSION_REVOKED.
        return SERVER.equals(fact.stream()) && List.of("SESSION_ENDED", "SESSION_REVOKED")
                .contains(fact.type());
    }

    /** Projects sanitized contextual markers.
     * @param facts complete bounded transition facts
     * @param gaps recorded gap/reconciliation facts
     * @param range applied interval
     * @return payload-free markers; health reports never imply verified total recovery
     */
    public static List<Marker> markers(List<Transition> facts, List<Gap> gaps, Range range) {
        List<Marker> markers = new ArrayList<>();
        if (range.empty()) {
            return markers;
        }
        for (Transition fact : facts) {
            if (!fact.at().isBefore(range.fromTs()) && fact.at().isBefore(range.toTs())
                    && !fact.type().startsWith("SESSION_")) {
                markers.add(eventMarker(facts, fact));
            }
        }
        for (Gap gap : gaps) {
            boolean visible = gap.from() == null ? !gap.detectedAt().isBefore(range.fromTs())
                    && gap.detectedAt().isBefore(range.toTs())
                    : gap.from().isBefore(range.toTs()) && gap.to().isAfter(range.fromTs());
            if (visible) {
                markers.add(gapMarker(gap, range));
            }
        }
        return markers;
    }

    private static Marker eventMarker(List<Transition> facts, Transition fact) {
        return new Marker(fact.type(), fact.sessionId(), fact.at(), null, "OBSERVED_RECEIPT",
                fact.id(), "NOT_ESTABLISHED", fact.erased() ? "UNDETERMINED" : fact.reasonCode(),
                neighbor(facts, fact, true), neighbor(facts, fact, false), null, null, fact.erased(),
                fact.erased() ? null : fact.pendingCount());
    }

    private static Marker gapMarker(Gap gap, Range range) {
        return new Marker(gap.kind(), gap.sessionId(),
                gap.from() == null ? null : TelemetryWindow.later(gap.from(), range.fromTs()),
                gap.to() == null ? null : TelemetryWindow.earlier(gap.to(), range.toTs()),
                gap.from() == null ? "SEQUENCE_ONLY" : "RECORDED_SIGNAL_INTERVAL", gap.id(),
                gap.recovery(), "UNDETERMINED", gap.before(), gap.after(), gap.fromSeq(), gap.toSeq(), false, null);
    }

    /** Marks current metadata disagreement without inventing missing historical transitions.
     * @param sessions bounded current metadata
     * @param facts complete bounded observed transition facts
     * @return explicit missing-history markers
     */
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    public static List<Marker> discrepancies(List<Session> sessions, List<Transition> facts) {
        List<Marker> markers = new ArrayList<>();
        for (Session session : sessions) {
            var lifecycle = facts.stream().filter(fact -> fact.sessionId().equals(session.id())
                    && relevant(fact, LIFECYCLE, null)).max(ORDER).orElse(null);
            var liveness = facts.stream().filter(fact -> fact.sessionId().equals(session.id())
                    && "SESSION_STATE_CHANGED".equals(fact.type()) && SERVER.equals(fact.stream()))
                    .max(ORDER).orElse(null);
            if (lifecycle == null || !Objects.equals(session.state(), state(lifecycle, LIFECYCLE))
                    || "ACTIVE".equals(session.state()) && (liveness == null
                    || !Objects.equals(session.liveness(), liveness.liveness()))) {
                markers.add(new Marker("STATE_HISTORY_INCOMPLETE", session.id(), null, null,
                        "CURRENT_METADATA_COMPARISON", session.id(), "NOT_ESTABLISHED", "UNDETERMINED",
                        reference(lifecycle), reference(liveness), null, null, false, null));
            }
        }
        return markers;
    }

    private static Reference neighbor(List<Transition> facts, Transition target, boolean before) {
        var candidates = facts.stream().filter(fact -> fact.sessionId().equals(target.sessionId())
                && fact.stream().equals(target.stream()) && (!target.type().startsWith(CAPTURE_PREFIX)
                || fact.type().startsWith(CAPTURE_PREFIX) && Objects.equals(fact.component(), target.component())))
                .filter(fact -> before ? ORDER.compare(fact, target) < 0 : ORDER.compare(fact, target) > 0);
        return reference((before ? candidates.max(ORDER) : candidates.min(ORDER)).orElse(null));
    }

    /** Enriches unknown intervals with independent boundary facts, without changing state.
     * @param spans observed spans
     * @param gaps recorded gap facts and surrounding envelopes
     * @param edges bounded independent boundary envelopes
     * @return the same states with available explicit context
     */
    public static List<Span> contextualize(List<Span> spans, List<Gap> gaps, List<ContextEvent> edges) {
        return spans.stream().map(span -> {
            if (!UNKNOWN.equals(span.state())) {
                return span;
            }
            var gap = gaps.stream().filter(value -> value.sessionId().equals(span.sessionId())
                    && value.from() != null && !value.from().isAfter(span.fromTs())
                    && value.to() != null && value.to().isAfter(span.fromTs())).findFirst().orElse(null);
            Reference before = gap == null ? span.contextBefore() : gap.before();
            Reference after = gap == null ? span.contextAfter() : gap.after();
            var own = edges.stream().filter(edge -> edge.sessionId().equals(span.sessionId()))
                    .map(ContextEvent::reference).toList();
            if (before == null) {
                before = own.stream().filter(value -> value.serverTs().isBefore(span.fromTs()))
                        .max(Comparator.comparing(Reference::serverTs).thenComparing(Reference::sourceId)).orElse(null);
            }
            if (after == null) {
                after = own.stream().filter(value -> !value.serverTs().isBefore(span.toTs()))
                        .min(Comparator.comparing(Reference::serverTs).thenComparing(Reference::sourceId)).orElse(null);
            }
            return new Span(span.sessionId(), span.axis(), span.component(), span.state(), span.fromTs(), span.toTs(),
                    span.sourceEventId(), span.precision(), before, after);
        }).toList();
    }

    private static Reference reference(Transition fact) {
        return fact == null ? null : new Reference("EVENTS", fact.id(), fact.at(), fact.type(),
                fact.stream(), fact.origin(), fact.storedConfidence());
    }

    /** State and provenance must be selected together.
     * @param state observed or explicitly unknown state
     * @param precision source limitation
     */
    private record Observation(String state, String precision) { }
}
