package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AnchorSummary;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.CapturerHealth;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.EvidenceSummary;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.GapSummary;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.SessionSummary;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceSessionReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.AssessmentGap;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapKind;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapRepositoryPort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.TrackedGap;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Builds the summary read model of an attempt (CON-502, TML-024). Every list and map is
 * empty rather than null. The chain verdict and the gaps come from the stored evidence and
 * the append-only gap store, so the summary never recomputes what ingestion or the gap
 * detector already wrote, and it never loads a payload. The confidence counts run over the
 * projected labels (CON-500), which is a read-time view and never a stored write.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AssessmentEvidenceSummaryService {

    /** Verdict of a session whose stored client chain has no broken link. */
    private static final String VERDICT_OK = "OK";

    /** Verdict of a session with at least one broken chain link. */
    private static final String VERDICT_BREAK = "BREAK";

    /** Event type of a capturer that stopped recording. */
    private static final String CAPTURE_INTERRUPTED = "CAPTURE_INTERRUPTED";

    /** Read access to the sessions of the attempt. */
    private final EvidenceSessionReadRepository sessions;

    /** Read access to the events of the attempt. */
    private final AssessmentEventReadRepository events;

    /** Append-only store of the detected gaps. */
    private final GapRepositoryPort gaps;

    /** Flag evaluation. */
    private final FlagEvaluator flagEvaluator;

    /** Read-time confidence projection (CON-500). */
    private final ConfidenceProjectionService confidenceProjection;

    /**
     * Creates the summary service.
     * @param sessionReadRepository read access to sessions
     * @param eventReadRepository read access to events
     * @param gapRepository append-only store of detected gaps
     * @param flags flag evaluation
     * @param confidenceProjectionService read-time confidence projection
     */
    public AssessmentEvidenceSummaryService(EvidenceSessionReadRepository sessionReadRepository,
            AssessmentEventReadRepository eventReadRepository, GapRepositoryPort gapRepository,
            FlagEvaluator flags, ConfidenceProjectionService confidenceProjectionService) {
        this.sessions = sessionReadRepository;
        this.events = eventReadRepository;
        this.gaps = gapRepository;
        this.flagEvaluator = flags;
        this.confidenceProjection = confidenceProjectionService;
    }

    /**
     * Builds the summary of an attempt.
     * @param attemptId the attempt
     * @return the summary
     */
    public EvidenceSummary summarize(UUID attemptId) {
        String id = attemptId.toString();
        List<EvidenceSessionReadRepository.StoredSession> storedSessions = sessions.findByAttempt(id);
        Set<UUID> brokenChains = events.findBrokenChainLinks(id).stream()
                .map(AssessmentEventReadRepository.BrokenChainLink::sessionId)
                .collect(Collectors.toSet());
        List<SessionSummary> sessionSummaries = sessionSummaries(storedSessions, brokenChains);
        FlagEvaluator.FlagEvaluation evaluation = flagEvaluator.evaluateWithCorroboration(id);
        return new EvidenceSummary(attemptId, sessionSummaries, chainVerdict(sessionSummaries),
                gapSummaries(storedSessions), evaluation.flags(), capturers(id),
                confidenceCounts(id, evaluation.corroborations()),
                anchors());
    }

    private List<SessionSummary> sessionSummaries(List<EvidenceSessionReadRepository.StoredSession> storedSessions,
            Set<UUID> brokenChains) {
        List<SessionSummary> summaries = new ArrayList<>();
        for (EvidenceSessionReadRepository.StoredSession session : storedSessions) {
            String verdict = brokenChains.contains(session.sessionId()) ? VERDICT_BREAK : VERDICT_OK;
            summaries.add(new SessionSummary(session.sessionId(), session.state(), session.createdAt(),
                    session.endedAt(), verdict));
        }
        return List.copyOf(summaries);
    }

    private String chainVerdict(List<SessionSummary> attemptSessions) {
        boolean anyBreak = attemptSessions.stream()
                .anyMatch(session -> VERDICT_BREAK.equals(session.chainVerdict()));
        return anyBreak ? VERDICT_BREAK : VERDICT_OK;
    }

    private List<GapSummary> gapSummaries(List<EvidenceSessionReadRepository.StoredSession> storedSessions) {
        List<GapSummary> summaries = new ArrayList<>();
        for (EvidenceSessionReadRepository.StoredSession session : storedSessions) {
            for (TrackedGap tracked : gaps.findBySession(session.sessionId())) {
                summaries.add(toSummary(tracked));
            }
        }
        return List.copyOf(summaries);
    }

    private GapSummary toSummary(TrackedGap tracked) {
        AssessmentGap gap = tracked.gap();
        String status = tracked.status().name();
        if (gap.kind() == GapKind.SEQ_GAP) {
            return new GapSummary(GapSummary.KIND_SEQ_GAP, gap.seqRange().from(), gap.seqRange().to(),
                    null, null, status);
        }
        return new GapSummary(GapSummary.KIND_HEARTBEAT_GAP, 0L, 0L,
                gap.silence().from(), gap.silence().to(), status);
    }

    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    private List<CapturerHealth> capturers(String attemptId) {
        Map<String, CapturerHealth> latest = new LinkedHashMap<>();
        for (AssessmentEventReadRepository.CaptureHealthEvent event : events.findCaptureHealthEvents(attemptId)) {
            if (event.component() == null) {
                continue;
            }
            String state = CAPTURE_INTERRUPTED.equals(event.type())
                    ? CapturerHealth.STATE_INTERRUPTED : CapturerHealth.STATE_ACTIVE;
            latest.put(event.component(), new CapturerHealth(event.component(), state, event.reason(),
                    event.serverTs()));
        }
        return List.copyOf(latest.values());
    }

    private Map<String, Integer> confidenceCounts(String attemptId,
            Map<UUID, CorroborationPort.Corroboration> corroborations) {
        // TML-003: the registration of an observed run backs the corroboration as a reference;
        // it is not an evidence item of the panel, so it never counts on its own.
        List<CorroborationPort.EvidenceFact> facts = events.findProjectionFacts(attemptId).stream()
                .filter(fact -> !RunObservationService.isRegistration(fact.stream(), fact.source()))
                .toList();
        return confidenceProjection.countsByLabel(facts, corroborations);
    }

    private List<AnchorSummary> anchors() {
        // Pending (EVS-014): no ANCHOR_PUBLISHED emitter exists yet, so there is nothing to verify.
        // The daily anchor job belongs to epic #6278. An empty list is honest; never invent an anchor.
        return List.of();
    }
}
