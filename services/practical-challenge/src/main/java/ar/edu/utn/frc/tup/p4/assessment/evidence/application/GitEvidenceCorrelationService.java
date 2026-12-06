package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceProperties;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Correlates client file activity with complete, attested Git push diffs. One analysis
 * drives both confidence and flags, so the meanings of "matched" and "unexplained"
 * cannot drift apart.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.GodClass"})
public final class GitEvidenceCorrelationService implements CorroborationPort {

    /** Name exposed in the confidence explanation. */
    static final String RULE = "GIT_PUSH_DIFF_MATCH";

    /** Client file change event. */
    private static final String FILE_CHANGED = "FILE_CHANGED";

    /** Attested accepted push event. */
    private static final String GIT_PUSH_ACCEPTED = "GIT_PUSH_ACCEPTED";

    /** Read access to the minimal event projection. */
    private final AssessmentEventReadRepository events;

    /** Configurable matching and activity windows. */
    private final EvidenceProperties properties;

    /** JSON reader for the two catalog payloads. */
    private final ObjectMapper json;

    /** The edits an agent made, which explain lines no file event reported. */
    private final AgentEditCorrelationService agentEdits;

    /**
     * Creates the correlation service.
     * @param eventReadRepository read access to the evidence projection
     * @param evidenceProperties configured correlation windows
     * @param objectMapper payload JSON reader
     * @param agentEditCorrelation the edits an agent made
     */
    public GitEvidenceCorrelationService(AssessmentEventReadRepository eventReadRepository,
            EvidenceProperties evidenceProperties, ObjectMapper objectMapper,
            AgentEditCorrelationService agentEditCorrelation) {
        this.events = eventReadRepository;
        this.properties = evidenceProperties;
        this.json = objectMapper;
        this.agentEdits = agentEditCorrelation;
    }

    @Override
    public Optional<Corroboration> corroborate(EvidenceFact fact) {
        return Optional.ofNullable(analyze(fact.attemptId()).corroborations().get(fact.eventId()));
    }

    @Override
    public Map<UUID, Corroboration> corroborateAll(List<EvidenceFact> facts) {
        Map<UUID, Corroboration> matches = new LinkedHashMap<>();
        facts.stream().map(EvidenceFact::attemptId).distinct().forEach(attemptId -> {
            Map<UUID, Corroboration> attemptMatches = analyze(attemptId).corroborations();
            facts.stream().filter(fact -> attemptId.equals(fact.attemptId()))
                    .map(EvidenceFact::eventId).filter(attemptMatches::containsKey)
                    .forEach(eventId -> matches.put(eventId, attemptMatches.get(eventId)));
        });
        return Map.copyOf(matches);
    }

    /**
     * Analyzes all relevant events of one attempt with no per-item storage reads.
     * @param attemptId the attempt
     * @return corroborations and per-push signal inputs
     */
    public GitEvidenceAnalysis analyze(String attemptId) {
        List<Activity> activities = new ArrayList<>();
        List<FileEdit> edits = new ArrayList<>();
        List<Push> pushes = new ArrayList<>();
        for (AssessmentEventReadRepository.GitEvidenceEvent event : events.findGitEvidenceEvents(attemptId)) {
            activities.add(new Activity(event.eventId(), event.sessionId(), event.serverTs(), event.type()));
            if (FILE_CHANGED.equals(event.type())) {
                fileEdit(event).ifPresent(edits::add);
            } else if (GIT_PUSH_ACCEPTED.equals(event.type())) {
                push(event).ifPresent(pushes::add);
            }
        }

        List<AgentEditAnalysis.Match> agentMatches = pushes.isEmpty() ? List.of()
                : agentEdits.analyze(attemptId).matches();
        Map<UUID, Corroboration> corroborations = new LinkedHashMap<>();
        List<PushAnalysis> pushAnalyses = new ArrayList<>();
        Set<UUID> consumedFileEvents = new LinkedHashSet<>();
        for (Push push : pushes) {
            List<Activity> preceding = precedingActivity(activities, push,
                    properties.thresholds().silentPushWindow());
            PushAnalysis pushAnalysis = analyzePush(push, edits, consumedFileEvents, preceding, agentMatches);
            pushAnalyses.add(pushAnalysis);
            for (UUID eventId : pushAnalysis.corroboratedFileEventIds()) {
                corroborations.put(eventId, new Corroboration(RULE, List.of(push.eventId())));
            }
            consumedFileEvents.addAll(pushAnalysis.consideredFileEventIds());
        }
        return new GitEvidenceAnalysis(Map.copyOf(corroborations), List.copyOf(pushAnalyses));
    }

    // Lines an agent patch added to a file before a push that no file event reported: the patch was applied (it is
    // not discarded), it is inside the correlation window and the editor event that applied it is not one of the
    // file events already counted for the push.
    private long agentLines(List<AgentEditAnalysis.Match> matches, String path, Push push, List<FileEdit> counted) {
        Instant from = push.serverTs().minus(properties.thresholds().gitCorrelationWindow());
        Set<UUID> countedIds = new LinkedHashSet<>();
        counted.forEach(edit -> countedIds.add(edit.eventId()));
        long lines = 0;
        for (AgentEditAnalysis.Match match : matches) {
            boolean applied = match.classification() == AgentEditAnalysis.Provenance.AGENT_APPLIED
                    || match.classification() == AgentEditAnalysis.Provenance.AGENT_APPLIED_THEN_EDITED;
            if (applied && path.equals(match.call().path()) && !match.call().at().isBefore(from)
                    && !match.call().at().isAfter(push.serverTs())
                    && (match.appliedEventId() == null || !countedIds.contains(match.appliedEventId()))) {
                lines += match.call().linesAdded();
            }
        }
        return lines;
    }

    private PushAnalysis analyzePush(Push push, List<FileEdit> edits, Set<UUID> consumedFileEvents,
            List<Activity> preceding, List<AgentEditAnalysis.Match> agentMatches) {
        if (!push.diffComplete()) {
            return new PushAnalysis(push.eventId(), false, push.addedLines(), push.removedLines(), 0, 0,
                    preceding.stream().map(Activity::eventId).toList(), List.of(), List.of());
        }
        Instant from = push.serverTs().minus(properties.thresholds().gitCorrelationWindow());
        List<FileEdit> relevantEdits = new ArrayList<>();
        for (FileEdit edit : edits) {
            if (edit.sessionId().equals(push.sessionId()) && !edit.serverTs().isBefore(from)
                    && !edit.serverTs().isAfter(push.serverTs()) && !consumedFileEvents.contains(edit.eventId())
                    && push.fileDeltas().containsKey(edit.path())) {
                relevantEdits.add(edit);
            }
        }

        long explainedAdded = 0;
        long explainedRemoved = 0;
        List<UUID> corroborated = new ArrayList<>();
        List<UUID> considered = relevantEdits.stream().map(FileEdit::eventId).toList();
        for (Map.Entry<String, LineDelta> entry : push.fileDeltas().entrySet()) {
            List<FileEdit> pathEdits = relevantEdits.stream()
                    .filter(edit -> entry.getKey().equals(edit.path())).toList();
            long reportedAdded = pathEdits.stream().mapToLong(FileEdit::addedLines).sum();
            long reportedRemoved = pathEdits.stream().mapToLong(FileEdit::removedLines).sum();
            long agentAdded = agentLines(agentMatches, entry.getKey(), push, pathEdits);
            explainedAdded = Math.addExact(explainedAdded,
                    Math.min(entry.getValue().addedLines(), reportedAdded + agentAdded));
            explainedRemoved = Math.addExact(explainedRemoved,
                    Math.min(entry.getValue().removedLines(), reportedRemoved));
            if (!pathEdits.isEmpty() && reportedAdded == entry.getValue().addedLines()
                    && reportedRemoved == entry.getValue().removedLines()) {
                corroborated.addAll(pathEdits.stream().map(FileEdit::eventId).toList());
            }
        }
        return new PushAnalysis(push.eventId(), true, push.addedLines(), push.removedLines(),
                explainedAdded, explainedRemoved, preceding.stream().map(Activity::eventId).toList(),
                List.copyOf(corroborated), considered);
    }

    private List<Activity> precedingActivity(List<Activity> activities, Push push, Duration window) {
        Instant from = push.serverTs().minus(window);
        return activities.stream()
                .filter(activity -> !GIT_PUSH_ACCEPTED.equals(activity.type()))
                .filter(activity -> activity.sessionId().equals(push.sessionId()))
                .filter(activity -> !activity.serverTs().isBefore(from) && !activity.serverTs().isAfter(push.serverTs()))
                .toList();
    }

    private Optional<FileEdit> fileEdit(AssessmentEventReadRepository.GitEvidenceEvent event) {
        JsonNode payload = read(event.payload());
        String path = payload == null ? "" : payload.path("path").asString("");
        if (path.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new FileEdit(event.eventId(), event.sessionId(), event.serverTs(), path,
                nonNegative(payload, "linesAdded"), nonNegative(payload, "linesRemoved")));
    }

    private Optional<Push> push(AssessmentEventReadRepository.GitEvidenceEvent event) {
        JsonNode payload = read(event.payload());
        if (payload == null) {
            return Optional.empty();
        }
        List<String> changedFiles = changedFiles(payload.path("changedFiles"));
        Map<String, LineDelta> fileDeltas = fileDeltas(payload.path("fileDeltas"));
        boolean complete = payload.path("diffComplete").asBoolean(false)
                && (changedFiles.isEmpty() || !fileDeltas.isEmpty());
        return Optional.of(new Push(event.eventId(), event.sessionId(), event.serverTs(),
                complete, nonNegative(payload, "addedLines"), nonNegative(payload, "removedLines"),
                Map.copyOf(fileDeltas)));
    }

    private List<String> changedFiles(JsonNode files) {
        List<String> changedFiles = new ArrayList<>();
        if (files.isArray()) {
            for (JsonNode file : files) {
                String path = file.isTextual() ? file.asString("") : file.path("path").asString("");
                if (!path.isBlank()) {
                    changedFiles.add(path);
                }
            }
        }
        return List.copyOf(changedFiles);
    }

    private Map<String, LineDelta> fileDeltas(JsonNode deltas) {
        Map<String, LineDelta> fileDeltas = new LinkedHashMap<>();
        if (deltas.isArray()) {
            for (JsonNode delta : deltas) {
                String path = delta.path("path").asString("");
                if (!path.isBlank()) {
                    fileDeltas.put(path, new LineDelta(nonNegative(delta, "addedLines"),
                            nonNegative(delta, "removedLines")));
                }
            }
        }
        return Map.copyOf(fileDeltas);
    }

    private JsonNode read(String payload) {
        try {
            return json.readTree(payload);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    private long nonNegative(JsonNode node, String field) {
        return Math.max(0L, node.path(field).asLong(0L));
    }

    private record Activity(UUID eventId, UUID sessionId, Instant serverTs, String type) {
    }

    private record FileEdit(UUID eventId, UUID sessionId, Instant serverTs, String path,
            long addedLines, long removedLines) {
    }

    private record LineDelta(long addedLines, long removedLines) {
    }

    private record Push(UUID eventId, UUID sessionId, Instant serverTs, boolean diffComplete,
            long addedLines, long removedLines, Map<String, LineDelta> fileDeltas) {
    }

    /**
     * All Git-derived evidence for one attempt.
     * @param corroborations exact client-to-push matches by client event id
     * @param pushes signal inputs for each chronological accepted push
     */
    public record GitEvidenceAnalysis(Map<UUID, Corroboration> corroborations,
            List<PushAnalysis> pushes) {
    }

    /**
     * Signal inputs for one accepted push.
     * @param eventId push event
     * @param diffComplete whether line comparison is conclusive
     * @param addedLines attested additions
     * @param removedLines attested removals
     * @param explainedAddedLines additions covered by file telemetry
     * @param explainedRemovedLines removals covered by file telemetry
     * @param precedingTelemetryEventIds client file or PTY activity in the silent-push window
     * @param corroboratedFileEventIds exact per-path diff matches
     * @param consideredFileEventIds file events consumed by this chronological push comparison
     */
    public record PushAnalysis(UUID eventId, boolean diffComplete, long addedLines, long removedLines,
            long explainedAddedLines, long explainedRemovedLines, List<UUID> precedingTelemetryEventIds,
            List<UUID> corroboratedFileEventIds, List<UUID> consideredFileEventIds) {
    }
}
