package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Corroboration rule of runs (CON-500, TML-003): a client {@code RUN_STARTED} or
 * {@code RUN_FINISHED} is corroborated when the server holds its own observation of
 * the same run — the trusted app registered it through the session route, and the
 * server stored a SERVER {@code RUN_FINISHED} event. The identity is the
 * {@code runId} within the session, never a client-chosen label; without a server
 * observation the item stays {@code CLIENT_REPORTED}.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public class RunObservationCorrelationService {

    /**
     * Name exposed in the confidence explanation.
     */
    static final String RULE = "RUN_OBSERVED_MATCH";

    /**
     * Read access to the run events of an attempt, both streams.
     */
    private final AssessmentEventReadRepository events;

    /**
     * Finds the client run declarations the server observed.
     * @param attemptId the attempt
     * @return corroborations keyed by client event id, empty when nothing was observed
     */
    public Map<UUID, CorroborationPort.Corroboration> corroborationsFor(String attemptId) {
        List<AssessmentEventReadRepository.RunEvent> runs = events.findRunEvents(attemptId);
        Map<String, UUID> observed = new LinkedHashMap<>();
        for (AssessmentEventReadRepository.RunEvent run : runs) {
            if ("SERVER".equals(run.stream()) && "RUN_FINISHED".equals(run.type())) {
                observed.putIfAbsent(keyOf(run), run.eventId());
            }
        }
        if (observed.isEmpty()) {
            return Map.of();
        }
        Map<UUID, CorroborationPort.Corroboration> matches = new LinkedHashMap<>();
        for (AssessmentEventReadRepository.RunEvent run : runs) {
            if (!"CLIENT".equals(run.stream())) {
                continue;
            }
            UUID serverEvent = observed.get(keyOf(run));
            if (serverEvent != null) {
                matches.put(run.eventId(), new CorroborationPort.Corroboration(RULE, List.of(serverEvent)));
            }
        }
        return Map.copyOf(matches);
    }

    private String keyOf(AssessmentEventReadRepository.RunEvent run) {
        return run.sessionId() + "/" + run.runId();
    }
}
