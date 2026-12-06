package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.DefensePointsResponse;

import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Picks up to four stretches of code to ask the student about in an oral defense. The candidates are the stretches
 * the signals already point at, in the order a professor would ask: a paste that resembles a tutor response, a
 * block of code that appeared at once, a large insertion and an outside paste. Each point cites the events behind
 * it and shows only the first lines of the text, when the text was ever recorded. It is a reason to ask, never a
 * charge.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.CognitiveComplexity"})
public class DefensePointsService {

    /** Most points returned. */
    public static final int MAX_POINTS = 4;

    /** Most lines of a fragment. */
    private static final int MAX_FRAGMENT_LINES = 12;

    /** Most characters of a fragment. */
    private static final int MAX_FRAGMENT_CHARS = 800;

    /** Order in which the signals are asked about; the lowest comes first. */
    private static final Map<String, Integer> PRIORITY = Map.of("PASTE_BURST_VS_AI", 0,
            "AGENT_APPLIED_THEN_EDITED", 1, "AGENT_APPLIED", 1, "SUDDEN_COMPLETION", 2,
            "LARGE_INSERTION", 3, "PASTE_AFTER_FOCUS_LOSS", 4, "EXTERNAL_PASTE", 4);

    /** The flags of the attempt. */
    private final FlagEvaluator flags;

    /** Reads the stored payload of one event. */
    private final AssessmentEventPayloadService payloads;

    /** The edits an agent made. */
    private final AgentEditCorrelationService agentEdits;

    /**
     * Creates the service.
     * @param flagEvaluator the flags of the attempt
     * @param payloadService reads the stored payload of one event
     * @param agentEditCorrelation the edits an agent made
     */
    public DefensePointsService(FlagEvaluator flagEvaluator, AssessmentEventPayloadService payloadService,
            AgentEditCorrelationService agentEditCorrelation) {
        this.flags = flagEvaluator;
        this.payloads = payloadService;
        this.agentEdits = agentEditCorrelation;
    }

    /**
     * Picks the points of an attempt.
     * @param attemptId the attempt
     * @return up to four points, most notable first
     */
    public DefensePointsResponse points(String attemptId) {
        List<Candidate> candidates = new ArrayList<>();
        for (TimelineFlag flag : flags.evaluate(attemptId)) {
            if (PRIORITY.containsKey(flag.code()) && !flag.evidenceEventIds().isEmpty()) {
                UUID anchor = flag.evidenceEventIds().get(flag.evidenceEventIds().size() - 1);
                candidates.add(new Candidate(PRIORITY.get(flag.code()), charsOf(flag), anchor, flag.code(),
                        fileOf(flag), flag.evidenceEventIds(), true));
            }
        }
        for (AgentEditAnalysis.Match match : agentEdits.analyze(attemptId).matches()) {
            String code = match.classification().name();
            if (PRIORITY.containsKey(code)) {
                List<UUID> evidence = new ArrayList<>(List.of(match.call().eventId()));
                if (match.appliedEventId() != null) {
                    evidence.add(match.appliedEventId());
                }
                candidates.add(new Candidate(PRIORITY.get(code), match.call().linesAdded(),
                        match.call().eventId(), code, match.call().path(), evidence, false));
            }
        }
        candidates.sort(Comparator.comparingInt(Candidate::priority).thenComparing(Comparator
                .comparingLong(Candidate::chars).reversed()));
        Set<UUID> used = new HashSet<>();
        List<DefensePointsResponse.Point> points = new ArrayList<>();
        for (Candidate candidate : candidates) {
            if (points.size() < MAX_POINTS && used.add(candidate.anchor())) {
                points.add(new DefensePointsResponse.Point(candidate.code(), candidate.file(),
                        candidate.fromFlag() ? fragment(attemptId, candidate.anchor()) : null, candidate.chars(),
                        candidate.evidence().stream().map(UUID::toString).toList()));
            }
        }
        return new DefensePointsResponse(attemptId, List.copyOf(points));
    }

    /**
     * A stretch that may be asked about: a signal, or an edit an agent made.
     *
     * @param priority the order of asking, lowest first
     * @param chars the size used to break ties; the lines an agent patch added for an agent edit
     * @param anchor the event shown as the fragment
     * @param code the reason code
     * @param file the file, or null
     * @param evidence the events behind the pick
     * @param fromFlag whether it comes from a flag, whose text may have been recorded
     */
    private record Candidate(int priority, long chars, UUID anchor, String code, String file, List<UUID> evidence,
            boolean fromFlag) {
    }

    private static long charsOf(TimelineFlag flag) {
        JsonNode detail = flag.detail();
        return Math.max(detail.path("chars").asLong(0L), detail.path("pasteChars").asLong(0L));
    }

    private static String fileOf(TimelineFlag flag) {
        String file = flag.detail().path("file").asString(flag.detail().path("path").asString(""));
        return file.isEmpty() ? null : file;
    }

    private String fragment(String attemptId, UUID eventId) {
        JsonNode payload;
        try {
            payload = payloads.payload(UUID.fromString(attemptId), eventId);
        } catch (RuntimeException unavailable) {
            return null;
        }
        if (payload == null || payload.path("erased").asBoolean(false)) {
            return null;
        }
        String text = payload.has("content") ? payload.path("content").asString("")
                : payload.has("diff") ? String.join("\n", EditPaceSignalService.newLines(
                        payload.path("diff").asString(""), List.of())) : "";
        if (text.isBlank()) {
            return null;
        }
        String head = String.join("\n", text.lines().limit(MAX_FRAGMENT_LINES).toList());
        return head.length() <= MAX_FRAGMENT_CHARS ? head : head.substring(0, MAX_FRAGMENT_CHARS);
    }
}
