package ar.edu.utn.frc.tup.p4.assessment.gap.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;

import ar.edu.utn.frc.tup.p4.assessment.gap.domain.AssessmentGap;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapKind;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapRepositoryPort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.GapSourcePort;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SeqRange;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.SessionWatch;
import ar.edu.utn.frc.tup.p4.assessment.gap.domain.TrackedGap;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;

/**
 * Records the gaps of one session as UNEXPLAINED (ING-006). Missing seq ranges and heartbeat
 * silences are separate rows. Recording is idempotent: a gap already stored is not stored again,
 * so the sweep can run any number of times.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class GapDetectionService {

    /** Read-only sessions and evidence. */
    private final GapSourcePort source;

    /** Append-only gap store. */
    private final GapRepositoryPort gaps;

    /** Pure gap rules. */
    private final GapDetector detector;

    /** Heartbeat interval agreed with the app (CON-204). */
    private final Duration heartbeatInterval;

    /**
     * Creates the service.
     *
     * @param gapSource read-only sessions and evidence
     * @param gapRepository append-only gap store
     * @param gapDetector pure gap rules
     * @param assessmentProperties module configuration, read for the heartbeat interval
     */
    public GapDetectionService(GapSourcePort gapSource, GapRepositoryPort gapRepository, GapDetector gapDetector,
            AssessmentProperties assessmentProperties) {
        this.source = gapSource;
        this.gaps = gapRepository;
        this.detector = gapDetector;
        this.heartbeatInterval = Duration.ofSeconds(assessmentProperties.session().heartbeatIntervalSec());
    }

    /**
     * Detects and records the new gaps of a session.
     *
     * @param session read-only view of the session
     * @param now the current moment, also used as detection time
     * @return how many gaps were recorded for the first time
     */
    public int detect(SessionWatch session, Instant now) {
        int recorded = 0;
        List<SeqRange> known = gaps.findBySession(session.sessionId()).stream()
                .map(TrackedGap::gap).filter(gap -> gap.kind() == GapKind.SEQ_GAP).map(AssessmentGap::seqRange)
                .toList();
        for (SeqRange range : detector.missingRanges(source.clientSeqs(session.sessionId()),
                session.lastClientSeq())) {
            // A part of a recorded gap that is still missing (a partial fill) is not a new gap.
            boolean covered = known.stream()
                    .anyMatch(existing -> existing.contains(range.from()) && existing.contains(range.to()));
            if (!covered && gaps.recordIfAbsent(AssessmentGap.sequence(session.sessionId(), range, now))) {
                recorded++;
            }
        }
        boolean silenceRecorded = detector.silence(session.lastSignalAt(), now, heartbeatInterval)
                .map(silence -> gaps.recordIfAbsent(AssessmentGap.heartbeat(session.sessionId(), silence, now)))
                .orElse(false);
        return silenceRecorded ? recorded + 1 : recorded;
    }
}
