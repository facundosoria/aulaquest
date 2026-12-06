package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Aggregate;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository.Batch;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Point;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Range;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Series;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Grouped envelope counts and batch diagnostics, never execution counts or a fraud score. */
@SuppressWarnings("PMD.CommentSize")
public final class TelemetrySeriesProjection {
    /** Diagnostic milliseconds converted to seconds explicitly. */
    private static final double MILLIS_PER_SECOND = 1000.0;

    /** Utility with no mutable or injectable state. */
    private TelemetrySeriesProjection() { }

    /** Builds sparse numeric series.
     * @param events grouped visible event envelopes
     * @param tutor grouped visible interaction outcomes
     * @param batches complete bounded accepted batch facts
     * @param range applied interval
     * @param seconds fixed grid resolution
     * @return numeric series retaining raw fact origin and stream
     */
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    public static List<Series> project(List<Aggregate> events, List<Aggregate> tutor, List<Batch> batches,
            Range range, int seconds) {
        Map<Key, List<Point>> grouped = new LinkedHashMap<>();
        for (Aggregate fact : java.util.stream.Stream.concat(events.stream(), tutor.stream()).toList()) {
            Key key = new Key(fact.type(), fact.stream(), fact.origin(), fact.outcome());
            grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new Point(fact.bucket(), fact.value()));
        }
        List<Series> series = new ArrayList<>();
        grouped.forEach((key, points) -> series.add(new Series(key.type() + ":" + key.stream() + ":" + key.origin()
                + (key.outcome() == null ? "" : ":" + key.outcome()), group(key.type()), key.type(), key.stream(),
                key.origin(), key.outcome(), "TUTOR_INTERACTION".equals(key.type()) ? "interactions" : "events",
                List.copyOf(points))));
        Map<Instant, List<Batch>> cadence = new TreeMap<>();
        batches.stream().filter(batch -> !batch.acceptedAt().isBefore(range.fromTs())
                && batch.acceptedAt().isBefore(range.toTs())).forEach(batch -> cadence
                .computeIfAbsent(TelemetryWindow.grid(batch.acceptedAt(), seconds), ignored -> new ArrayList<>())
                .add(batch));
        if (!cadence.isEmpty()) {
            List<Point> counts = new ArrayList<>();
            List<Point> signed = new ArrayList<>();
            List<Point> absolute = new ArrayList<>();
            cadence.forEach((bucket, values) -> {
                counts.add(new Point(bucket, values.size()));
                signed.add(new Point(bucket, values.stream().mapToDouble(Batch::skewMs).average().orElseThrow()
                        / MILLIS_PER_SECOND));
                absolute.add(new Point(bucket, values.stream().mapToDouble(value -> Math.abs((double) value.skewMs()))
                        .max().orElseThrow() / MILLIS_PER_SECOND));
            });
            series.add(batchSeries("BATCH_ACCEPTED", "batches", counts));
            series.add(batchSeries("BATCH_SKEW_SIGNED_MEAN", "seconds", signed));
            series.add(batchSeries("BATCH_SKEW_ABSOLUTE_MAX", "seconds", absolute));
        }
        return List.copyOf(series);
    }

    private static Series batchSeries(String type, String unit, List<Point> points) {
        return new Series(type, "QUALITY", type, "STORE", "EVIDENCE_STORE", null, unit, List.copyOf(points));
    }

    /** Resolves a versioned localization group.
     * @param type original event type
     * @return closed versioned group or safe fallback for a new/historical type
     */
    public static String group(String type) {
        return switch (type) {
            case "SESSION_STARTED", "SESSION_ENDED", "SESSION_REVOKED", "SESSION_SUPERSEDED",
                    "SESSION_STATE_CHANGED", "HEARTBEAT", "CLIENT_LOGOUT", "APP_QUIT" -> "CONNECTION";
            case "FILE_CHANGED", "FILE_SNAPSHOT", "PTY_COMMAND", "PTY_OUTPUT", "EDITOR_COPY", "EDITOR_PASTE", "EDITOR_INSERTION",
                    "APP_FOCUS_LOST", "APP_FOCUS_GAINED", "ENV_REPORTED", "PREVIEW_WINDOW_OPENED", "PREVIEW_WINDOW_CLOSED",
                    "DEVTOOLS_OPENED", "DEVTOOLS_CLOSED" -> "WORKSPACE";
            case "RUN_STARTED", "RUN_FINISHED", "RUN_OBSERVED", "PUSH_ACCEPTED", "ATTEMPT_FROZEN",
                    "GIT_PUSH_ACCEPTED", "BROWSER_CONSOLE_SUMMARY", "BROWSER_CONSOLE_LOG",
                    "DEVTOOLS_CONSOLE_COMMAND" -> "EXECUTION";
            case "TUTOR_INTERACTION", "AI_REQUEST", "AI_RESPONSE", "AI_POLICY_DENIED", "IDE_AI_SETTINGS_CHANGED",
                    "AI_TOOL_CALL", "AI_TURN_FINISHED", "AGENT_EDIT_APPLIED", "AGENT_EDIT_REVERTED", "AGENT_EDIT_PROPOSED",
                    "AGENT_EDIT_RESOLVED" -> "AI";
            case "CAPTURE_INTERRUPTED", "CAPTURE_RESUMED", "BUFFER_RESUMED", "EGRESS_BLOCKED",
                    "REDACTION_APPLIED", "PAYLOAD_ERASED", "INGESTION_REJECTED" -> "QUALITY";
            default -> "QUALITY";
        };
    }

    /** Identity preserves CLIENT/SERVER duplication as separate reports, not inferred real actions.
     * @param type event type
     * @param stream original stream
     * @param origin original source
     * @param outcome tutor outcome, nullable
     */
    private record Key(String type, String stream, String origin, String outcome) { }
}
