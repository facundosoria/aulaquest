package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Gap;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Session;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Transition;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Range;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Span;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Reference;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static ar.edu.utn.frc.tup.p4.assessment.evidence.TelemetryFixtures.START;
import static org.assertj.core.api.Assertions.assertThat;

class TelemetryStateProjectionTest {
    private final UUID session = UUID.randomUUID();
    private final Range range = new Range(START.plusSeconds(10), START.plusSeconds(100));

    @Test
    void startNeverInventsOnlineAndNoFactsRemainUnknown() {
        var started = fact("SESSION_STARTED", 0, null, null, false);
        var spans = project(List.of(started), List.of(), null);
        assertThat(axis(spans, "LIFECYCLE")).extracting(Span::state).containsExactly("ACTIVE");
        assertThat(axis(spans, "LIVENESS")).extracting(Span::state).containsExactly("UNKNOWN");
        assertThat(project(List.of(), List.of(), null)).allMatch(span -> "UNKNOWN".equals(span.state()));
        assertThat(TelemetryStateProjection.spans(List.of(), List.of(), List.of(), range)).isEmpty();
    }

    @Test
    void oldCarryInAndClosureAreClippedAndAxesStaySeparate() {
        var spans = project(List.of(fact("SESSION_STARTED", 0, null, null, false),
                fact("SESSION_STATE_CHANGED", 1, "ONLINE", null, false),
                fact("SESSION_ENDED", 50, null, null, false)), List.of(), 50L);
        assertThat(axis(spans, "LIVENESS")).extracting(Span::state).containsExactly("ONLINE", "CLOSED");
        assertThat(axis(spans, "LIVENESS").getFirst().fromTs()).isEqualTo(range.fromTs());
        assertThat(axis(spans, "LIVENESS").getLast().toTs()).isEqualTo(range.toTs());
        assertThat(axis(spans, "LIFECYCLE")).extracting(Span::state).containsExactly("ACTIVE", "ENDED");
    }

    @Test
    void missingServerClosureUsesOnlyExplicitMetadataClosureAndNotCurrentOnline() {
        var spans = project(List.of(fact("SESSION_STATE_CHANGED", 1, "ONLINE", null, false)), List.of(), 30L);
        assertThat(axis(spans, "LIFECYCLE")).extracting(Span::state).containsExactly("UNKNOWN", "CLOSED");
        assertThat(axis(spans, "LIVENESS")).extracting(Span::state).containsExactly("ONLINE", "CLOSED");
        assertThat(axis(spans, "LIFECYCLE").getLast().precision()).isEqualTo("METADATA_CLOSURE");
    }

    @Test
    void captureInterruptionWithHeartbeatDoesNotChangeLivenessAndErasureInvalidatesClassification() {
        var spans = project(List.of(fact("SESSION_STATE_CHANGED", 1, "ONLINE", null, false),
                fact("CAPTURE_INTERRUPTED", 5, null, "PTY", false),
                fact("CAPTURE_RESUMED", 20, null, "PTY", true),
                fact("CAPTURE_RESUMED", 30, null, "PTY", false)), List.of(), null);
        assertThat(axis(spans, "LIVENESS")).extracting(Span::state).containsExactly("ONLINE");
        assertThat(axis(spans, "CAPTURE").stream().filter(span -> "PTY".equals(span.component())).toList())
                .extracting(Span::state).containsExactly("INTERRUPTED_REPORTED", "UNKNOWN", "AVAILABLE_REPORTED");
        assertThat(axis(spans, "CAPTURE")).anyMatch(span -> "UNKNOWN".equals(span.component()));
    }

    @Test
    void observedClosureStopsCaptureEvenWhenCurrentMetadataHasNotCaughtUp() {
        var spans = project(List.of(fact("CAPTURE_RESUMED", 1, null, "PTY", false),
                fact("SESSION_ENDED", 50, null, null, false)), List.of(), null);
        assertThat(axis(spans, "CAPTURE")).extracting(Span::state)
                .containsExactly("AVAILABLE_REPORTED", "CLOSED");
        assertThat(axis(spans, "CAPTURE").getLast().fromTs()).isEqualTo(START.plusSeconds(50));
    }

    @Test
    void replacementNoticeBelongsToTheNewSessionAndNeverClosesItsObservedAxes() {
        UUID replacement = UUID.randomUUID();
        var sessions = List.of(new Session(session, START, START.plusSeconds(20), "REVOKED", "OFFLINE"),
                new Session(replacement, START.plusSeconds(20), null, "ACTIVE", "ONLINE"));
        // SessionExchangeService records the notice and STARTED on the replacement, not the revoked session.
        var facts = List.of(fact("SESSION_STARTED", 0, null, null, false),
                fact("SESSION_STATE_CHANGED", 1, "ONLINE", null, false),
                fact("CAPTURE_RESUMED", 2, null, "PTY", false),
                fact("SESSION_REVOKED", 20, null, null, false),
                new Transition(replacement, UUID.randomUUID(), START.plusSeconds(20), 1,
                        "SESSION_SUPERSEDED", "SERVER", "SESSION_SERVICE", null, null, false,
                        "UNDETERMINED", null, "ATTESTED"),
                new Transition(replacement, UUID.randomUUID(), START.plusSeconds(20), 2,
                        "SESSION_STARTED", "SERVER", "SESSION_SERVICE", null, null, false,
                        "UNDETERMINED", null, "ATTESTED"),
                new Transition(replacement, UUID.randomUUID(), START.plusSeconds(25), 3,
                        "SESSION_STATE_CHANGED", "SERVER", "SESSION_SERVICE", "ONLINE", null, false,
                        "UNDETERMINED", null, "ATTESTED"),
                new Transition(replacement, UUID.randomUUID(), START.plusSeconds(30), 1,
                        "CAPTURE_RESUMED", "CLIENT", "AGENT", null, "PTY", false,
                        "UNDETERMINED", null, "CLIENT_REPORTED"));
        var spans = TelemetryStateProjection.spans(sessions, facts, List.of(), range);
        var current = spans.stream().filter(span -> span.sessionId().equals(replacement)).toList();
        assertThat(axis(current, "LIFECYCLE")).extracting(Span::state).containsExactly("ACTIVE");
        assertThat(axis(current, "LIVENESS")).extracting(Span::state).containsExactly("UNKNOWN", "ONLINE");
        assertThat(axis(current, "CAPTURE")).extracting(Span::state)
                .containsExactly("UNKNOWN", "AVAILABLE_REPORTED");
        assertThat(spans.stream().filter(span -> span.sessionId().equals(session)
                && !span.fromTs().isBefore(START.plusSeconds(20)) && !"LIFECYCLE".equals(span.axis())))
                .isNotEmpty().allMatch(span -> "CLOSED".equals(span.state()));

        var zoomed = TelemetryStateProjection.spans(sessions, facts, List.of(),
                new Range(START.plusSeconds(40), START.plusSeconds(80)));
        var carryIn = zoomed.stream().filter(span -> span.sessionId().equals(replacement)).toList();
        assertThat(axis(carryIn, "LIVENESS")).extracting(Span::state).containsExactly("ONLINE");
        assertThat(axis(carryIn, "CAPTURE")).extracting(Span::state).containsExactly("AVAILABLE_REPORTED");
    }

    @Test
    void timedGapIsUnknownEvenAfterRecoveryButSequenceGapNeverInventsTimes() {
        var before = new Reference("EVENTS", UUID.randomUUID(), START, "HEARTBEAT", "CLIENT", "AGENT", "CLIENT_REPORTED");
        var after = new Reference("EVENTS", UUID.randomUUID(), START.plusSeconds(50), "HEARTBEAT", "CLIENT", "AGENT",
                "CLIENT_REPORTED");
        var gap = new Gap(session, UUID.randomUUID(), "HEARTBEAT_GAP", START.plusSeconds(20), START.plusSeconds(40),
                START.plusSeconds(41), null, null, "RECOVERED", before, after);
        var sequence = new Gap(session, UUID.randomUUID(), "SEQ_GAP", null, null, START.plusSeconds(45), 3L, 6L,
                "PARTIAL", before, after);
        var facts = List.of(fact("SESSION_STATE_CHANGED", 1, "ONLINE", null, false));
        assertThat(axis(project(facts, List.of(gap, sequence), null), "LIVENESS")).extracting(Span::state)
                .containsExactly("ONLINE", "UNKNOWN", "UNKNOWN");
        var markers = TelemetryStateProjection.markers(facts, List.of(gap, sequence), range);
        assertThat(markers.get(1).atTs()).isNull();
        assertThat(markers.get(1).toTs()).isNull();
        assertThat(markers.get(1).fromSeq()).isEqualTo(3);
        assertThat(markers.get(1).recoveryState()).isEqualTo("PARTIAL");
        assertThat(markers.getFirst().before()).isEqualTo(before);
        assertThat(markers.getFirst().after()).isEqualTo(after);
    }

    @Test
    void exactEdgesAndSameTimestampTransitionsRespectDeterministicTieBreak() {
        Transition first = new Transition(session, UUID.randomUUID(), START.plusSeconds(10), 1,
                "SESSION_STATE_CHANGED", "SERVER", "SESSION_SERVICE", "ONLINE", null, false, "UNDETERMINED", null, "ATTESTED");
        Transition last = new Transition(session, UUID.randomUUID(), START.plusSeconds(10), 2,
                "SESSION_STATE_CHANGED", "SERVER", "SESSION_SERVICE", "OFFLINE", null, false, "UNDETERMINED", null, "ATTESTED");
        var spans = project(List.of(last, first, fact("SESSION_STATE_CHANGED", 100, "ONLINE", null, false)),
                List.of(), null);
        assertThat(axis(spans, "LIVENESS")).extracting(Span::state).containsExactly("OFFLINE");
        assertThat(axis(spans, "LIVENESS").getFirst().contextAfter().serverTs()).isEqualTo(range.toTs());
    }

    @Test
    void overlappingSessionsUnknownComponentsAndOutOfRangeMarkersStayIsolated() {
        UUID other = UUID.randomUUID();
        var sessions = List.of(new Session(session, START, null, "ACTIVE", "ONLINE"),
                new Session(other, START.plusSeconds(50), null, "ACTIVE", "ONLINE"));
        var facts = List.of(fact("SESSION_REVOKED", 30, null, null, false),
                fact("CAPTURE_INTERRUPTED", 20, null, null, false), fact("BUFFER_RESUMED", 40, null, null, false),
                fact("RUN_STARTED", 100, null, null, false));
        var spans = TelemetryStateProjection.spans(sessions, facts, List.of(), range);
        assertThat(spans.stream().filter(span -> span.sessionId().equals(other)).toList())
                .allMatch(span -> "UNKNOWN".equals(span.state()));
        var markers = TelemetryStateProjection.markers(facts, List.of(), range);
        assertThat(markers).hasSize(2).allMatch(marker -> "NOT_ESTABLISHED".equals(marker.recoveryState()));
        assertThat(TelemetryStateProjection.markers(facts, List.of(), new Range(START, START))).isEmpty();
        assertThat(TelemetryStateProjection.spans(sessions, facts, List.of(), new Range(START, START))).isEmpty();
        assertThat(TelemetryStateProjection.spans(List.of(new Session(other, range.toTs(), null, "ACTIVE", "ONLINE")),
                facts, List.of(), range)).isEmpty();
    }

    @Test
    void contextDoesNotCrossSessionsAndNeverChangesUnknownState() {
        var before = new Reference("EVENTS", UUID.randomUUID(), START, "HEARTBEAT", "CLIENT", "AGENT", "CLIENT_REPORTED");
        var after = new Reference("EVENTS", UUID.randomUUID(), START.plusSeconds(110), "RUN_FINISHED", "SERVER", "ENGINE", "ATTESTED");
        var edges = List.of(new ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.ContextEvent(
                session, before), new ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.ContextEvent(
                session, after), new ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.ContextEvent(
                UUID.randomUUID(), new Reference("EVENTS", UUID.randomUUID(), START.plusSeconds(9), "HEARTBEAT", "CLIENT", "AGENT",
                        "CLIENT_REPORTED")));
        var result = TelemetryStateProjection.contextualize(project(List.of(), List.of(), null), List.of(), edges);
        assertThat(result).allMatch(span -> "UNKNOWN".equals(span.state()));
        assertThat(result).allMatch(span -> before.equals(span.contextBefore()) && after.equals(span.contextAfter()));
        var gap = new Gap(session, UUID.randomUUID(), "HEARTBEAT_GAP", range.fromTs(), range.toTs(), range.toTs(),
                null, null, "UNEXPLAINED", before, after);
        assertThat(TelemetryStateProjection.contextualize(result, List.of(gap), List.of()))
                .allMatch(span -> before.equals(span.contextBefore()) && after.equals(span.contextAfter()));
        var known = project(List.of(fact("SESSION_STATE_CHANGED", 1, "OFFLINE", null, false)), List.of(), null);
        assertThat(TelemetryStateProjection.contextualize(known, List.of(), edges))
                .anyMatch(span -> "OFFLINE".equals(span.state()));
    }

    @Test
    void metadataDiscrepancyIsMarkedAndReportedHealthReasonNeverImpliesRecovery() {
        var current = List.of(new Session(session, START, null, "ACTIVE", "ONLINE"));
        var start = fact("SESSION_STARTED", 0, null, null, false);
        var online = fact("SESSION_STATE_CHANGED", 1, "ONLINE", null, false);
        assertThat(TelemetryStateProjection.discrepancies(current, List.of(start, online))).isEmpty();
        assertThat(TelemetryStateProjection.discrepancies(current, List.of(start))).hasSize(1);
        assertThat(TelemetryStateProjection.discrepancies(current, List.of())).hasSize(1);
        assertThat(TelemetryStateProjection.discrepancies(current, List.of(fact("SESSION_SUPERSEDED", 5, null, null, false))))
                .singleElement().satisfies(marker -> {
                    assertThat(marker.markerType()).isEqualTo("STATE_HISTORY_INCOMPLETE");
                    assertThat(marker.atTs()).isNull();
                });
        var health = new Transition(session, UUID.randomUUID(), START.plusSeconds(20), 3, "BUFFER_RESUMED", "CLIENT",
                "AGENT", null, null, false, "DISK_FULL", 4L, "CLIENT_REPORTED");
        var markers = TelemetryStateProjection.markers(List.of(health), List.of(), range);
        assertThat(markers.getFirst().reasonCode()).isEqualTo("DISK_FULL");
        assertThat(markers.getFirst().reportedPendingCount()).isEqualTo(4);
        assertThat(markers.getFirst().recoveryState()).isEqualTo("NOT_ESTABLISHED");
    }

    private List<Span> project(List<Transition> facts, List<Gap> gaps, Long closedAt) {
        return TelemetryStateProjection.spans(List.of(new Session(session, START,
                closedAt == null ? null : START.plusSeconds(closedAt), closedAt == null ? "ACTIVE" : "ENDED", "ONLINE")),
                facts, gaps, range);
    }

    private List<Span> axis(List<Span> spans, String axis) {
        return spans.stream().filter(span -> axis.equals(span.axis())).toList();
    }

    private Transition fact(String type, long offset, String liveness, String component, boolean erased) {
        return new Transition(session, UUID.randomUUID(), START.plusSeconds(offset), offset + 1, type,
                type.startsWith("SESSION_") ? "SERVER" : "CLIENT", "AGENT", liveness, component, erased, "UNDETERMINED", null,
                type.startsWith("SESSION_") ? "ATTESTED" : "CLIENT_REPORTED");
    }
}
