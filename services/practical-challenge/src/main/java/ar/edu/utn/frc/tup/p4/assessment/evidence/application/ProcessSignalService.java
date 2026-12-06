package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.FlagCode;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EditPaceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.ProcessSignalProperties;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Signals about how the work was written over time. They are heuristics nobody has calibrated against real
 * attempts, so each one is off unless its setting turns it on, and each flag says so. They never conclude
 * anything about the student: a person who plans the solution on paper also writes it in one pass.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.TooManyMethods"})
public class ProcessSignalService {

    /** What every flag of this service carries. */
    static final String CAVEAT = "Uncalibrated heuristic: it describes how the code appeared, not who wrote it.";

    /** Factor that rounds a ratio to three decimals. */
    private static final double RATIO_PRECISION = 1000.0;

    /** Most edit events a flag lists. */
    private static final int MAX_EVIDENCE = 50;

    /** Edit event type. */
    private static final String FILE_CHANGED = "FILE_CHANGED";

    /** Paste event type. */
    private static final String PASTE = "EDITOR_PASTE";

    /** Insertion event type. */
    private static final String INSERTION = "EDITOR_INSERTION";

    /** App focus regained event type. */
    private static final String FOCUS_GAINED = "APP_FOCUS_GAINED";

    /** Only edits of existing files measure how the code was written. */
    private static final String MODIFY = "MODIFY";

    /** Read access to the stored evidence. */
    private final AssessmentEventReadRepository events;

    /** Settings of the signals. */
    private final ProcessSignalProperties properties;

    /** The start of a session to ignore, shared with the edit-pace signals. */
    private final EditPaceProperties editPace;

    /** JSON codec of the stored payloads. */
    private final JsonMapper json;

    /**
     * Creates the service.
     * @param eventReadRepository read access to the stored evidence
     * @param processSignalProperties settings of the signals
     * @param editPaceProperties settings shared with the edit-pace signals
     * @param jsonMapper the shared JSON mapper
     */
    public ProcessSignalService(AssessmentEventReadRepository eventReadRepository,
            ProcessSignalProperties processSignalProperties, EditPaceProperties editPaceProperties,
            JsonMapper jsonMapper) {
        this.events = eventReadRepository;
        this.properties = processSignalProperties;
        this.editPace = editPaceProperties;
        this.json = jsonMapper;
    }

    /**
     * Evaluates the signals that are turned on.
     * @param attemptId the attempt
     * @return the flags; empty with the default settings
     */
    public List<TimelineFlag> analyze(String attemptId) {
        boolean linear = properties.linear().enabled();
        boolean firstRun = properties.firstRun().enabled();
        boolean burst = properties.returnBurst().enabled();
        if (!linear && !firstRun && !burst) {
            return List.of();
        }
        List<Edit> edits = edits(attemptId);
        List<TimelineFlag> flags = new ArrayList<>();
        if (linear) {
            linearAuthorship(edits).ifPresent(flags::add);
        }
        if (firstRun) {
            firstRunSuccess(attemptId, edits).ifPresent(flags::add);
        }
        if (burst) {
            flags.addAll(returnThenBurst(attemptId, edits));
        }
        return flags;
    }

    private Optional<TimelineFlag> linearAuthorship(List<Edit> edits) {
        long added = edits.stream().mapToLong(Edit::added).sum();
        long removed = edits.stream().mapToLong(Edit::removed).sum();
        ProcessSignalProperties.Linear settings = properties.linear();
        if (added < settings.minAddedChars() || removed > added * settings.maxRemovalRatio()) {
            return Optional.empty();
        }
        ObjectNode detail = JsonNodeFactory.instance.objectNode()
                .put("addedChars", added).put("removedChars", removed)
                .put("removalRatio", Math.round(removed * RATIO_PRECISION / added) / RATIO_PRECISION)
                .put("minAddedChars", settings.minAddedChars())
                .put("maxRemovalRatio", settings.maxRemovalRatio())
                .put("caveat", CAVEAT);
        return Optional.of(TimelineFlag.of(FlagCode.LINEAR_AUTHORSHIP, largest(edits), detail));
    }

    private Optional<TimelineFlag> firstRunSuccess(String attemptId, List<Edit> edits) {
        Optional<AssessmentEventReadRepository.FinishedRun> first = events.findFinishedRuns(attemptId).stream()
                .filter(run -> run.exitCode() != null).findFirst();
        if (first.isEmpty() || first.get().exitCode() != 0) {
            return Optional.empty();
        }
        List<Edit> before = edits.stream().filter(edit -> !edit.at().isAfter(first.get().clientTs())).toList();
        long added = before.stream().mapToLong(Edit::added).sum();
        if (added < properties.firstRun().minAddedChars()) {
            return Optional.empty();
        }
        ObjectNode detail = JsonNodeFactory.instance.objectNode()
                .put("addedChars", added)
                .put("minAddedChars", properties.firstRun().minAddedChars())
                .put("firstRunAt", first.get().clientTs().toString())
                .put("caveat", CAVEAT);
        List<UUID> evidence = new ArrayList<>(List.of(first.get().eventId()));
        evidence.addAll(largest(before));
        return Optional.of(TimelineFlag.of(FlagCode.FIRST_RUN_SUCCESS, evidence, detail));
    }

    private List<TimelineFlag> returnThenBurst(String attemptId, List<Edit> edits) {
        ProcessSignalProperties.ReturnBurst settings = properties.returnBurst();
        List<AssessmentEventReadRepository.EditActivityEvent> activity = events.findClipboardEvents(attemptId);
        List<TimelineFlag> flags = new ArrayList<>();
        for (AssessmentEventReadRepository.EditActivityEvent event : activity) {
            if (!FOCUS_GAINED.equals(event.type()) || absence(event).compareTo(settings.minAbsence()) < 0) {
                continue;
            }
            Instant until = event.clientTs().plus(settings.window());
            boolean pasted = activity.stream().anyMatch(other -> isPaste(other)
                    && !other.clientTs().isBefore(event.clientTs()) && !other.clientTs().isAfter(until));
            List<Edit> inside = edits.stream().filter(edit -> edit.sessionId().equals(event.sessionId())
                    && !edit.at().isBefore(event.clientTs()) && !edit.at().isAfter(until)).toList();
            long chars = inside.stream().mapToLong(Edit::added).sum();
            if (!pasted && chars >= settings.minChars()) {
                ObjectNode detail = JsonNodeFactory.instance.objectNode()
                        .put("chars", chars)
                        .put("absenceSeconds", absence(event).toSeconds())
                        .put("windowSeconds", settings.window().toSeconds())
                        .put("minChars", settings.minChars())
                        .put("returnedAt", event.clientTs().toString())
                        .put("caveat", CAVEAT);
                List<UUID> evidence = new ArrayList<>(List.of(event.eventId()));
                evidence.addAll(largest(inside));
                flags.add(TimelineFlag.of(FlagCode.RETURN_THEN_BURST, evidence, detail));
            }
        }
        return flags;
    }

    private static boolean isPaste(AssessmentEventReadRepository.EditActivityEvent event) {
        return PASTE.equals(event.type()) || INSERTION.equals(event.type());
    }

    private Duration absence(AssessmentEventReadRepository.EditActivityEvent event) {
        JsonNode payload = read(event.payload());
        long millis = payload == null ? 0L : Math.max(0L, payload.path("durationMs").asLong(0L));
        return Duration.ofMillis(millis);
    }

    private List<UUID> largest(List<Edit> edits) {
        return edits.stream().sorted(Comparator.comparingLong(Edit::added).reversed()).limit(MAX_EVIDENCE)
                .map(Edit::eventId).toList();
    }

    private List<Edit> edits(String attemptId) {
        Map<UUID, Instant> starts = new HashMap<>();
        events.findFirstClientTsBySession(attemptId)
                .forEach(start -> starts.put(start.sessionId(), start.firstClientTs()));
        List<Edit> edits = new ArrayList<>();
        for (AssessmentEventReadRepository.EditActivityEvent event : events.findEditActivityEvents(attemptId)) {
            if (!FILE_CHANGED.equals(event.type())) {
                continue;
            }
            JsonNode payload = read(event.payload());
            Instant start = starts.get(event.sessionId());
            if (payload == null || !MODIFY.equals(payload.path("op").asString(""))
                    || start != null && event.clientTs().isBefore(start.plus(editPace.sessionWarmup()))) {
                continue;
            }
            String diff = payload.path("diff").asString("");
            edits.add(new Edit(event.eventId(), event.sessionId(), event.clientTs(),
                    EditPaceSignalService.newChars(diff), removedChars(diff)));
        }
        return edits;
    }

    /**
     * Characters of the lines a diff removes that nothing adds back unchanged; a line rewritten as it was is not
     * a deletion.
     * @param diff the unified diff
     * @return the characters of the removed lines, without the leading minus
     */
    static long removedChars(String diff) {
        Map<String, Integer> added = new HashMap<>();
        for (String line : diff.split("\n")) {
            if (line.startsWith("+") && !line.startsWith("+++")) {
                added.merge(line.substring(1).stripTrailing(), 1, Integer::sum);
            }
        }
        long chars = 0;
        for (String line : diff.split("\n")) {
            if (line.startsWith("-") && !line.startsWith("---")
                    && added.merge(line.substring(1).stripTrailing(), -1, Integer::sum) < 0) {
                chars += line.stripTrailing().length() - 1L;
            }
        }
        return chars;
    }

    private JsonNode read(String payload) {
        try {
            return json.readTree(payload);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private record Edit(UUID eventId, UUID sessionId, Instant at, long added, long removed) {
    }
}
