package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.RunObservationRequest;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.RunObservationResponse;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

/**
 * Registers a run the trusted desktop app observed as a SERVER fact (TML-003): the
 * server holds its own {@code RUN_FINISHED} event, so the client's run declaration
 * can be corroborated by identity ({@code runId}). The server observes the
 * registration, not the execution: the runner runs on the student's machine. A run
 * registered twice keeps its first observation, so a retried call is idempotent.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class RunObservationService {

    /**
     * Type of the stored observation, the same type the client declares (CON-104).
     */
    static final String EVENT_TYPE = "RUN_FINISHED";

    /**
     * Source of the server-observed run, distinct from the client's relay.
     */
    static final String EVENT_SOURCE = "RUN_OBSERVER";

    /**
     * Append-only SERVER stream of the session.
     */
    private final JdbcServerEventAppender serverEvents;

    /**
     * Reads the already observed runs of a session.
     */
    private final AssessmentEventReadRepository events;

    /**
     * Time source.
     */
    private final Clock clock;

    /**
     * Stores the observation of a finished run of a session.
     * @param sessionId the session the token authenticated
     * @param request the run facts the app reported
     * @return the stored run and when the server observed it
     */
    @Transactional
    public RunObservationResponse observe(UUID sessionId, RunObservationRequest request) {
        if (!serverEvents.lockSession(sessionId)) {
            throw new IllegalStateException("The run observation session no longer exists");
        }
        Optional<Instant> already = events.findObservedRunAt(sessionId, request.runId());
        if (already.isPresent()) {
            return new RunObservationResponse(request.runId(), already.get());
        }
        Instant at = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        serverEvents.append(sessionId, EVENT_TYPE, EVENT_SOURCE, payloadOf(request), at);
        return new RunObservationResponse(request.runId(), at);
    }

    private ObjectNode payloadOf(RunObservationRequest request) {
        ObjectNode payload = JsonNodeFactory.instance.objectNode()
                .put("runId", request.runId())
                .put("kind", request.kind())
                .put("toolchainAlias", request.toolchainAlias())
                .put("imageDigest", request.imageDigest())
                .put("command", request.command())
                .put("exitCode", request.exitCode())
                .put("durationMs", request.durationMs())
                .put("terminatedBy", request.terminatedBy());
        if (request.testSummary() != null) {
            ObjectNode summary = payload.putObject("testSummary");
            summary.put("passed", request.testSummary().passed());
            summary.put("failed", request.testSummary().failed());
            summary.put("skipped", request.testSummary().skipped());
        }
        return payload;
    }

    /**
     * Whether a stored event is the registration of a run the app observed (TML-003).
     * The registration backs the corroboration rule as a reference only: the evidence
     * panel reads it out, so a run is never listed twice and the registration is never
     * taken for an independent observation of the execution.
     * @param stream the stored stream
     * @param source the stored source
     * @return true when the event is the registration of an observed run
     */
    static boolean isRegistration(String stream, String source) {
        return "SERVER".equals(stream) && EVENT_SOURCE.equals(source);
    }
}
