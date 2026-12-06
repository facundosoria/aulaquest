package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The summary read model (CON-502, TML-024). Every list and map is empty, never null.
 *
 * @param attemptId the attempt
 * @param sessions the sessions of the attempt
 * @param chainVerdict the aggregate chain verdict
 * @param gaps the gaps, reconciled ones included
 * @param flags the flags
 * @param capturers the health of the capture components that reported
 * @param confidenceCounts the count per confidence label
 * @param anchors the per-day anchor status
 */
@SuppressWarnings("PMD.CommentSize")
public record EvidenceSummary(UUID attemptId, List<SessionSummary> sessions, String chainVerdict,
        List<GapSummary> gaps, List<TimelineFlag> flags, List<CapturerHealth> capturers,
        Map<String, Integer> confidenceCounts, List<AnchorSummary> anchors) {
}
