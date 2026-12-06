package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.CodeReplayResponse;

import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Rebuilds the sequence of changes of the code of an attempt from its recorded edits. The agent records every
 * change as a bounded diff of the whole file (at most 64 KiB), so the lines it adds are the state of the file after
 * the change, and a diff cut at the limit is flagged as partial instead of being presented as complete. Pages are
 * bounded because every step can carry that much text.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public class CodeReplayService {

    /** Steps in a page when the caller does not ask for a size. */
    public static final int DEFAULT_LIMIT = 20;

    /** Most steps a page may carry. */
    public static final int MAX_LIMIT = 100;

    /** Last line the agent appends when it cuts a diff at its size limit. */
    static final String TRUNCATED_MARK = "[diff truncated]";

    /** Edit event type. */
    private static final String FILE_CHANGED = "FILE_CHANGED";

    /** Read access to the stored evidence. */
    private final AssessmentEventReadRepository events;

    /** JSON codec of the stored payloads. */
    private final JsonMapper json;

    /**
     * Creates the service.
     * @param eventReadRepository read access to the stored evidence
     * @param jsonMapper the shared JSON mapper
     */
    public CodeReplayService(AssessmentEventReadRepository eventReadRepository, JsonMapper jsonMapper) {
        this.events = eventReadRepository;
        this.json = jsonMapper;
    }

    /**
     * Reads one page of the changes of an attempt.
     * @param attemptId the attempt
     * @param cursor the offset the page starts at, or null for the first page
     * @param limit steps per page, or null for the default
     * @return the page, grouped by file
     * @throws IllegalArgumentException when the cursor or the limit is invalid
     */
    public CodeReplayResponse read(String attemptId, String cursor, Integer limit) {
        int size = limit == null ? DEFAULT_LIMIT : limit;
        if (size < 1 || size > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_LIMIT);
        }
        int offset = offsetOf(cursor);
        List<AssessmentEventReadRepository.EditActivityEvent> edits = events.findEditActivityEvents(attemptId)
                .stream().filter(event -> FILE_CHANGED.equals(event.type())).toList();
        int end = Math.min(edits.size(), offset + size);
        Map<String, List<CodeReplayResponse.Step>> byFile = new LinkedHashMap<>();
        for (int index = Math.min(offset, edits.size()); index < end; index++) {
            AssessmentEventReadRepository.EditActivityEvent event = edits.get(index);
            JsonNode payload = read(event.payload());
            String path = payload == null ? "" : payload.path("path").asString("");
            byFile.computeIfAbsent(path, key -> new ArrayList<>()).add(step(event, payload));
        }
        List<CodeReplayResponse.FileReplay> files = new ArrayList<>();
        byFile.forEach((path, steps) -> files.add(new CodeReplayResponse.FileReplay(path, List.copyOf(steps))));
        return new CodeReplayResponse(attemptId, edits.size(), end < edits.size() ? Integer.toString(end) : null,
                List.copyOf(files));
    }

    private CodeReplayResponse.Step step(AssessmentEventReadRepository.EditActivityEvent event, JsonNode payload) {
        if (payload == null || payload.path("erased").asBoolean(false)) {
            return new CodeReplayResponse.Step(event.eventId().toString(), event.clientTs(), null, 0, 0, null, true,
                    true);
        }
        String diff = payload.path("diff").asString(null);
        boolean partial = diff == null || diff.endsWith(TRUNCATED_MARK);
        return new CodeReplayResponse.Step(event.eventId().toString(), event.clientTs(),
                payload.path("op").asString(""), payload.path("linesAdded").asInt(0),
                payload.path("linesRemoved").asInt(0), diff == null ? null : after(diff), partial, false);
    }

    /**
     * The state of the file after a change: the lines the diff adds, without the leading plus.
     * @param diff the recorded diff of the whole file
     * @return the text of the file after the change
     */
    static String after(String diff) {
        List<String> lines = new ArrayList<>();
        for (String line : diff.split("\n", -1)) {
            if (line.startsWith("+") && !line.startsWith("+++")) {
                lines.add(line.substring(1));
            }
        }
        return String.join("\n", lines);
    }

    private static int offsetOf(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return 0;
        }
        try {
            int offset = Integer.parseInt(cursor);
            if (offset < 0) {
                throw new IllegalArgumentException("cursor is invalid");
            }
            return offset;
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("cursor is invalid", invalid);
        }
    }

    private JsonNode read(String payload) {
        try {
            return json.readTree(payload);
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
