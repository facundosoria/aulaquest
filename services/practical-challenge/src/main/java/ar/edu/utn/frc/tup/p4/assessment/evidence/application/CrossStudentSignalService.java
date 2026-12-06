package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.FlagCode;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.CrossStudentReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.SharedSignalProperties;

import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Signals that need more than one attempt: the same outside text pasted by two students and the same device
 * used by two students. Both are limited to the students of one challenge, course and organization, so the
 * teacher who may read the attempt may read every attempt a flag names. Neither says who copied from whom, and
 * neither is a verdict: two students can share a computer, and a short snippet is pasted by many people.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public class CrossStudentSignalService {

    /** What a shared device does not prove, shown with the flag. */
    static final String DEVICE_NOTE = "Two students can legitimately share a computer. A different device key "
            + "proves nothing, and the key can be deleted.";

    /** What a shared paste does not prove, shown with the flag. */
    static final String PASTE_NOTE = "Both students pasted the same text from outside the editor. It does not say "
            + "who copied from whom, and the text may come from a common source such as the statement.";

    /** Reads the shared facts. */
    private final CrossStudentReadRepository repository;

    /** Thresholds of the signals. */
    private final SharedSignalProperties properties;

    /**
     * Creates the service.
     * @param crossStudentReadRepository reads the shared facts
     * @param sharedSignalProperties thresholds
     */
    public CrossStudentSignalService(CrossStudentReadRepository crossStudentReadRepository,
            SharedSignalProperties sharedSignalProperties) {
        this.repository = crossStudentReadRepository;
        this.properties = sharedSignalProperties;
    }

    /**
     * Evaluates the cross-student signals of an attempt.
     * @param attemptId the attempt
     * @return one flag per shared paste, then at most one flag for the shared device
     */
    public List<TimelineFlag> analyze(String attemptId) {
        List<TimelineFlag> flags = new ArrayList<>(sharedPastes(attemptId));
        List<String> devices = repository.findSharedDeviceAttempts(attemptId);
        if (!devices.isEmpty()) {
            ObjectNode detail = JsonNodeFactory.instance.objectNode().put("otherAttempts", devices.size())
                    .put("note", DEVICE_NOTE);
            listLimited(detail.putArray("otherAttemptIds"), devices);
            flags.add(TimelineFlag.of(FlagCode.SHARED_DEVICE, List.of(), detail));
        }
        return flags;
    }

    private List<TimelineFlag> sharedPastes(String attemptId) {
        Map<UUID, List<CrossStudentReadRepository.SharedPaste>> byPaste = new LinkedHashMap<>();
        for (CrossStudentReadRepository.SharedPaste paste
                : repository.findSharedPastes(attemptId, properties.minPasteChars())) {
            byPaste.computeIfAbsent(paste.eventId(), key -> new ArrayList<>()).add(paste);
        }
        List<TimelineFlag> flags = new ArrayList<>();
        byPaste.forEach((eventId, matches) -> {
            List<String> others = matches.stream().map(CrossStudentReadRepository.SharedPaste::otherAttemptId)
                    .distinct().toList();
            ObjectNode detail = JsonNodeFactory.instance.objectNode()
                    .put("chars", matches.get(0).chars())
                    .put("otherAttempts", others.size())
                    .put("minChars", properties.minPasteChars())
                    .put("note", PASTE_NOTE);
            listLimited(detail.putArray("otherAttemptIds"), others);
            flags.add(TimelineFlag.of(FlagCode.SHARED_EXTERNAL_PASTE, List.of(eventId), detail));
        });
        return flags;
    }

    private void listLimited(ArrayNode target, List<String> attemptIds) {
        attemptIds.stream().limit(properties.maxOtherAttempts()).forEach(target::add);
    }
}
