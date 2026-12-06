package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.CaptureDisabledEvidence;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.FlagCode;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceSessionReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapKind;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapRepositoryPort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapStatus;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.TrackedGap;

import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Produces the flags of an attempt (CON-501).
 *
 * <p>Every code whose input exists is produced. The image allowlist comes from the stack snapshot
 * persisted when the session paired; the authoritative stack source remains T02
 * ({@code ChallengeEnvironmentPort}).
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public class FlagEvaluator {

    /** A digest-pinned image reference of the CON-400 stack, as it appears in the snapshot JSON. */
    private static final Pattern STACK_DIGEST = Pattern.compile("sha256:[0-9a-fA-F]{64}");

    /** Read access to the stored events and batches. */
    private final AssessmentEventReadRepository events;

    /** Read access to the sessions of the attempt. */
    private final EvidenceSessionReadRepository sessions;

    /** Append-only store of the detected gaps. */
    private final GapRepositoryPort gaps;

    /** Thresholds and limits. */
    private final EvidenceProperties properties;

    /** Shared Git correlation used by confidence and Git-derived flags. */
    private final GitEvidenceCorrelationService gitCorrelation;

    /** Corroboration of the runs the server observed (TML-003). */
    private final RunObservationCorrelationService runCorrelation;

    /** Behavior signals of the editor telemetry. */
    private final BehaviorSignalService behaviorSignals;

    /**
     * Creates the evaluator.
     * @param eventReadRepository read access to events and batches
     * @param sessionReadRepository read access to sessions
     * @param gapRepository append-only store of detected gaps
     * @param evidenceProperties thresholds and limits
     * @param gitEvidenceCorrelation shared Git evidence analysis
     * @param runObservationCorrelation corroboration of the observed runs
     * @param behaviorSignalService editor behavior signals
     */
    public FlagEvaluator(AssessmentEventReadRepository eventReadRepository,
            EvidenceSessionReadRepository sessionReadRepository, GapRepositoryPort gapRepository,
            EvidenceProperties evidenceProperties, GitEvidenceCorrelationService gitEvidenceCorrelation,
            RunObservationCorrelationService runObservationCorrelation,
            BehaviorSignalService behaviorSignalService) {
        this.events = eventReadRepository;
        this.sessions = sessionReadRepository;
        this.gaps = gapRepository;
        this.properties = evidenceProperties;
        this.gitCorrelation = gitEvidenceCorrelation;
        this.runCorrelation = runObservationCorrelation;
        this.behaviorSignals = behaviorSignalService;
    }

    /**
     * Evaluates the flags of an attempt.
     * @param attemptId the attempt
     * @return the flags, in code order
     */
    public List<TimelineFlag> evaluate(String attemptId) {
        return evaluateWithCorroboration(attemptId).flags();
    }

    /**
     * Evaluates flags and corroborations from one shared attempt analysis: the Git
     * diff matches and the runs the server observed.
     * @param attemptId the attempt
     * @return flags and client-event corroborations from the same read snapshot
     */
    public FlagEvaluation evaluateWithCorroboration(String attemptId) {
        List<TimelineFlag> flags = new ArrayList<>();
        flags.addAll(chainBreaks(attemptId));
        flags.addAll(deviceChanged(attemptId));
        flags.addAll(imageDigestMismatch(attemptId));
        flags.addAll(captureDisabled(attemptId));
        flags.addAll(unexplainedGaps(attemptId));
        GitEvidenceCorrelationService.GitEvidenceAnalysis git = gitCorrelation.analyze(attemptId);
        flags.addAll(pushWithoutTelemetry(git));
        flags.addAll(unexplainedDiffLines(git));
        flags.addAll(unexplainedTreeChanges(attemptId));
        flags.addAll(behaviorSignals.analyze(attemptId));
        Map<UUID, CorroborationPort.Corroboration> corroborations = new LinkedHashMap<>(git.corroborations());
        corroborations.putAll(runCorrelation.corroborationsFor(attemptId));
        return new FlagEvaluation(List.copyOf(flags), Map.copyOf(corroborations));
    }

    private List<TimelineFlag> pushWithoutTelemetry(
            GitEvidenceCorrelationService.GitEvidenceAnalysis analysis) {
        List<TimelineFlag> flags = new ArrayList<>();
        for (GitEvidenceCorrelationService.PushAnalysis push : analysis.pushes()) {
            if (push.precedingTelemetryEventIds().isEmpty()) {
                ObjectNode detail = JsonNodeFactory.instance.objectNode()
                        .put("windowSeconds", properties.thresholds().silentPushWindow().toSeconds());
                flags.add(TimelineFlag.of(FlagCode.PUSH_WITHOUT_TELEMETRY, List.of(push.eventId()), detail));
            }
        }
        return flags;
    }

    private List<TimelineFlag> unexplainedDiffLines(
            GitEvidenceCorrelationService.GitEvidenceAnalysis analysis) {
        List<TimelineFlag> flags = new ArrayList<>();
        for (GitEvidenceCorrelationService.PushAnalysis push : analysis.pushes()) {
            long unexplainedAdded = Math.max(0L, push.addedLines() - push.explainedAddedLines());
            long unexplainedRemoved = Math.max(0L, push.removedLines() - push.explainedRemovedLines());
            if (!push.diffComplete() || unexplainedAdded == 0 && unexplainedRemoved == 0) {
                continue;
            }
            ObjectNode detail = JsonNodeFactory.instance.objectNode()
                    .put("addedLines", push.addedLines()).put("removedLines", push.removedLines())
                    .put("explainedAddedLines", push.explainedAddedLines())
                    .put("explainedRemovedLines", push.explainedRemovedLines())
                    .put("unexplainedAddedLines", unexplainedAdded)
                    .put("unexplainedRemovedLines", unexplainedRemoved);
            List<UUID> evidence = new ArrayList<>();
            evidence.add(push.eventId());
            evidence.addAll(push.consideredFileEventIds());
            flags.add(TimelineFlag.of(FlagCode.UNEXPLAINED_DIFF_LINES, evidence, detail));
        }
        return flags;
    }

    private List<TimelineFlag> unexplainedTreeChanges(String attemptId) {
        List<TimelineFlag> flags = new ArrayList<>();
        for (AssessmentEventReadRepository.TreeHashChange change
                : events.findTreeHashChangesWithoutFileEvents(attemptId)) {
            ObjectNode detail = JsonNodeFactory.instance.objectNode()
                    .put("reason", "TREE_HASH_CHANGED_WITHOUT_FILE_EVENT")
                    .put("batchId", change.batchId().toString());
            flags.add(TimelineFlag.of(FlagCode.UNEXPLAINED_DIFF_LINES,
                    List.of(change.evidenceEventId()), detail));
        }
        return flags;
    }

    private List<TimelineFlag> chainBreaks(String attemptId) {
        List<TimelineFlag> flags = new ArrayList<>();
        for (AssessmentEventReadRepository.BrokenChainLink link : events.findBrokenChainLinks(attemptId)) {
            ObjectNode detail = JsonNodeFactory.instance.objectNode()
                    .put("sessionId", link.sessionId().toString())
                    .put("seq", link.seq());
            flags.add(TimelineFlag.of(FlagCode.CHAIN_BREAK, List.of(link.eventId()), detail));
        }
        return flags;
    }

    /**
     * One flag per interruption of the capture extension that is firm proof of a disabled capture. The reason
     * and the server time are the facts; the event is the evidence. A plain lost heartbeat never produces it.
     * @param attemptId the attempt
     * @return one flag per firm interruption
     */
    private List<TimelineFlag> captureDisabled(String attemptId) {
        List<TimelineFlag> flags = new ArrayList<>();
        for (AssessmentEventReadRepository.CaptureDisabledEvent event : events.findCaptureDisabledEvents(attemptId)) {
            ObjectNode detail = JsonNodeFactory.instance.objectNode()
                    .put("reason", event.reason())
                    .put("at", event.serverTs().toString());
            FlagCode code = CaptureDisabledEvidence.REASON_EXTENSION_DISABLED.equals(event.reason())
                    ? FlagCode.CAPTURE_DISABLED : FlagCode.CAPTURE_LOST_WHILE_FILES_CHANGED;
            flags.add(TimelineFlag.of(code, List.of(event.eventId()), detail));
        }
        return flags;
    }

    private List<TimelineFlag> deviceChanged(String attemptId) {
        List<TimelineFlag> flags = new ArrayList<>();
        List<EvidenceSessionReadRepository.StoredSession> ordered = sessions.findByAttempt(attemptId);
        for (int index = 1; index < ordered.size(); index++) {
            EvidenceSessionReadRepository.StoredSession current = ordered.get(index);
            EvidenceSessionReadRepository.StoredSession previous = ordered.get(index - 1);
            // TML-017: compare installId, never the device key. A supersession is not always a change.
            if (current.previousSessionId() != null && current.installId() != null
                    && !current.installId().equals(previous.installId())) {
                ObjectNode detail = JsonNodeFactory.instance.objectNode()
                        .put("previousInstallId", String.valueOf(previous.installId()))
                        .put("newInstallId", String.valueOf(current.installId()));
                flags.add(TimelineFlag.of(FlagCode.DEVICE_CHANGED, List.of(), detail));
            }
        }
        return flags;
    }

    /**
     * TML-016: a toolchain digest declared by an ENV_REPORTED event or by a run
     * ({@code RUN_STARTED} / {@code RUN_FINISHED}) that is outside the CON-400 stack
     * snapshot of its session. The IDE image is not part of the stack, so it is never
     * compared; a session without a snapshot (old session or T02 unavailable) is never
     * flagged. A run declares the same digest when it starts and when it finishes, so
     * it is flagged once per run, anchored at the finished event when it exists.
     * @param attemptId the attempt
     * @return one flag per event (or run) with digests outside its session allowlist
     */
    private List<TimelineFlag> imageDigestMismatch(String attemptId) {
        Map<UUID, Set<String>> allowlists = digestAllowlists(attemptId);
        if (allowlists.isEmpty()) {
            return List.of();
        }
        Map<UUID, ReportedDigests> offendingByEvent = new LinkedHashMap<>();
        for (AssessmentEventReadRepository.EnvReportedDigest reported : events.findEnvReportedDigests(attemptId)) {
            collectOffending(offendingByEvent, allowlists, reported.eventId(), reported.sessionId(),
                    reported.digest());
        }
        for (AssessmentEventReadRepository.RunReportedDigest run : runsOf(attemptId)) {
            collectOffending(offendingByEvent, allowlists, run.eventId(), run.sessionId(), run.digest());
        }
        List<TimelineFlag> flags = new ArrayList<>();
        offendingByEvent.forEach((eventId, reported) -> flags.add(
                imageDigestFlag(eventId, reported, allowlists.get(reported.sessionId()))));
        return flags;
    }

    /**
     * The run declarations of an attempt, one per run: the finished event wins over the
     * started one, so a run that declares the same digest twice is not flagged twice.
     * A declaration without a run id stands alone.
     * @param attemptId the attempt
     * @return the representative declaration of every run
     */
    private List<AssessmentEventReadRepository.RunReportedDigest> runsOf(String attemptId) {
        Map<String, AssessmentEventReadRepository.RunReportedDigest> byRun = new LinkedHashMap<>();
        for (AssessmentEventReadRepository.RunReportedDigest run : events.findRunReportedDigests(attemptId)) {
            String key = run.runId() == null || run.runId().isBlank()
                    ? run.eventId().toString()
                    : run.sessionId() + "/" + run.runId();
            AssessmentEventReadRepository.RunReportedDigest current = byRun.get(key);
            if (current == null || !"RUN_FINISHED".equals(current.type())) {
                byRun.put(key, run);
            }
        }
        return List.copyOf(byRun.values());
    }

    private void collectOffending(Map<UUID, ReportedDigests> offendingByEvent, Map<UUID, Set<String>> allowlists,
            UUID eventId, UUID sessionId, String digestValue) {
        Set<String> allowed = allowlists.get(sessionId);
        String digest = digestValue == null ? "" : digestValue.trim().toLowerCase(Locale.ROOT);
        if (allowed == null || digest.isEmpty() || allowed.contains(digest)) {
            return;
        }
        offendingByEvent.computeIfAbsent(eventId, key -> new ReportedDigests(sessionId, new LinkedHashSet<>()))
                .digests().add(digest);
    }

    private Map<UUID, Set<String>> digestAllowlists(String attemptId) {
        Map<UUID, Set<String>> allowlists = new LinkedHashMap<>();
        for (EvidenceSessionReadRepository.StoredSession session : sessions.findByAttempt(attemptId)) {
            String snapshot = session.stackSnapshot();
            if (snapshot != null && !snapshot.isBlank()) {
                allowlists.put(session.sessionId(), digestsOf(snapshot));
            }
        }
        return allowlists;
    }

    private Set<String> digestsOf(String snapshot) {
        Set<String> digests = new LinkedHashSet<>();
        Matcher matcher = STACK_DIGEST.matcher(snapshot);
        while (matcher.find()) {
            digests.add(matcher.group().toLowerCase(Locale.ROOT));
        }
        return digests;
    }

    private TimelineFlag imageDigestFlag(UUID eventId, ReportedDigests reported, Set<String> allowed) {
        ObjectNode detail = JsonNodeFactory.instance.objectNode()
                .put("sessionId", reported.sessionId().toString());
        ArrayNode reportedDigests = detail.putArray("reported");
        reported.digests().stream().sorted().forEach(reportedDigests::add);
        ArrayNode expectedDigests = detail.putArray("expected");
        allowed.stream().sorted().forEach(expectedDigests::add);
        return TimelineFlag.of(FlagCode.IMAGE_DIGEST_MISMATCH, List.of(eventId), detail);
    }

    /**
     * One ENV_REPORTED event with the toolchain digests outside its session allowlist.
     *
     * @param sessionId the session that reported them
     * @param digests the reported digests outside the allowlist
     */
    private record ReportedDigests(UUID sessionId, Set<String> digests) {
    }

    private List<TimelineFlag> unexplainedGaps(String attemptId) {
        List<TimelineFlag> flags = new ArrayList<>();
        for (EvidenceSessionReadRepository.StoredSession session : sessions.findByAttempt(attemptId)) {
            for (TrackedGap tracked : gaps.findBySession(session.sessionId())) {
                if (tracked.status() == GapStatus.UNEXPLAINED) {
                    flags.add(TimelineFlag.of(FlagCode.UNEXPLAINED_GAP, List.of(), gapDetail(tracked)));
                }
            }
        }
        return flags;
    }

    private ObjectNode gapDetail(TrackedGap tracked) {
        ObjectNode detail = JsonNodeFactory.instance.objectNode()
                .put("kind", tracked.gap().kind().name())
                .put("detectedAt", tracked.gap().detectedAt().toString());
        if (tracked.gap().kind() == GapKind.SEQ_GAP) {
            detail.put("from", tracked.gap().seqRange().from()).put("to", tracked.gap().seqRange().to());
        } else {
            detail.put("fromAt", tracked.gap().silence().from().toString())
                    .put("toAt", tracked.gap().silence().to().toString());
        }
        return detail;
    }

    /**
     * Read-time signals and corroborations derived from one Git evidence analysis.
     * @param flags review-only flags
     * @param corroborations client event matches keyed by event id
     */
    public record FlagEvaluation(List<TimelineFlag> flags,
            Map<UUID, CorroborationPort.Corroboration> corroborations) {

        /** Keeps both projections immutable. */
        public FlagEvaluation {
            flags = List.copyOf(flags);
            corroborations = Map.copyOf(corroborations);
        }
    }
}
