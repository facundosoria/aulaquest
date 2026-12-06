package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.TelemetryQueryException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Lane;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.Range;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/** Builds one authorized chart read; does not call remotes, mutate evidence or compute summary flags. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttemptTelemetryService {
    /** Nanoseconds per configured timeout second. */
    private static final long NANOS_PER_SECOND = 1_000_000_000L;
    /** Payload-free bounded database facts. */
    private final TelemetryReadRepository repository;
    /** Projection resource limits. */
    private final TelemetryProperties limits;
    /** Existing CLOCK_SKEW flag threshold, never modified for display. */
    private final EvidenceProperties evidence;
    /** Existing admission grace. */
    private final AssessmentProperties assessment;
    /** Shared application JSON configuration also enforces actual serialized response size. */
    private final ObjectMapper mapper;
    /** Injectable response clock. */
    private final Clock clock;

    /** Creates the bounded read model using existing module configuration.
     * @param facts bounded local facts
     * @param budgets resource budgets
     * @param evidenceProperties existing flag thresholds
     * @param assessmentProperties existing admission grace
     * @param objectMapper HTTP JSON configuration
     * @param assessmentClock response clock
     */
    public AttemptTelemetryService(TelemetryReadRepository facts, TelemetryProperties budgets,
            EvidenceProperties evidenceProperties, AssessmentProperties assessmentProperties,
            ObjectMapper objectMapper, Clock assessmentClock) {
        this.repository = facts;
        this.limits = budgets;
        this.evidence = evidenceProperties;
        this.assessment = assessmentProperties;
        this.mapper = objectMapper;
        this.clock = assessmentClock;
    }

    /** Reads a local snapshot. Authorization must precede this call, including for empty ranges.
     * @param attemptId authorized attempt
     * @param from optional UTC range start
     * @param to optional UTC range end
     * @param bucket optional catalog resolution
     * @return bounded payload-free teacher projection
     */
    public AttemptTelemetryResponse read(String attemptId, String from, String to, Integer bucket) {
        Range explicit = TelemetryWindow.validate(from, to);
        TelemetryWindow.validateBucket(bucket);
        long started = System.nanoTime();
        try {
            AttemptTelemetryResponse result = repository.inSnapshot(() -> build(attemptId, explicit, bucket));
            if (mapper.writeValueAsBytes(result).length > limits.maxResponseBytes()) {
                throw new TelemetryQueryException(TelemetryQueryException.Code.BUDGET_EXCEEDED);
            }
            if (System.nanoTime() - started > limits.endpointTimeoutSeconds() * NANOS_PER_SECOND) {
                throw new TelemetryQueryException(TelemetryQueryException.Code.UNAVAILABLE);
            }
            return result;
        } catch (DataAccessException | TransactionException exception) {
            // No exception text, SQL or parameter values escape to the teacher.
            throw new TelemetryQueryException(TelemetryQueryException.Code.UNAVAILABLE, exception);
        }
    }

    private AttemptTelemetryResponse build(String attempt, Range explicit, Integer bucket) {
        Instant observed = repository.snapshotAt();
        TelemetryWindow window = TelemetryWindow.resolve(explicit, bucket, repository.period(attempt), observed,
                assessment.session().flushGrace());
        List<AttemptTelemetryResponse.Freshness> freshness = repository.freshness(attempt, observed);
        if (window.applied().empty()) {
            return new AttemptTelemetryResponse("1", "1", Instant.now(clock), observed, window.requested(), window.applied(),
                    window.period(), window.seconds(), window.buckets(), freshness, true,
                    List.of(), List.of(), List.of(), List.of(), List.of());
        }
        var sessions = repository.sessions(attempt);
        var transitions = repository.transitions(attempt);
        var gaps = repository.gaps(attempt);
        var batches = repository.batches(attempt);
        var series = TelemetrySeriesProjection.project(repository.events(attempt, window.applied(), window.seconds()),
                repository.tutor(attempt, window.applied(), window.seconds()), batches, window.applied(), window.seconds());
        var spans = TelemetryStateProjection.contextualize(
                TelemetryStateProjection.spans(sessions, transitions, gaps, window.applied()), gaps,
                repository.boundaryContext(attempt, window.applied()));
        var markers = TelemetryStateProjection.markers(transitions, gaps, window.applied());
        markers.addAll(TelemetryStateProjection.discrepancies(sessions, transitions));
        var episodes = TelemetryClockEpisodes.project(batches, gaps, sessions, window.applied(),
                evidence.thresholds().clockSkewMs(), limits.clockJoinWindow());
        if (series.size() > limits.maxSeries() || spans.size() > limits.maxSpans()
                || markers.size() + episodes.size() > limits.maxMarkers()) {
            throw new TelemetryQueryException(TelemetryQueryException.Code.BUDGET_EXCEEDED);
        }
        episodes = TelemetryClockEpisodes.withReferences(episodes, repository.episodeReferences(attempt, episodes));
        var lanes = sessions.stream().map(session -> new Lane(session.id(), session.state(), session.liveness(),
                session.endedAt(), false)).toList();
        return new AttemptTelemetryResponse("1", "1", Instant.now(clock), observed, window.requested(), window.applied(),
                window.period(), window.seconds(), window.buckets(), freshness, true, series, lanes, spans, markers, episodes);
    }
}
