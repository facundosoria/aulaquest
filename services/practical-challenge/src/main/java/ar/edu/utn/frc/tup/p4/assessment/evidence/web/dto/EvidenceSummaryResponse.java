package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.EvidenceSummary;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Summary read model on the wire (CON-502). Field names are snake_case, the wire
 * convention of this microservice.
 *
 * @param attemptId the attempt
 * @param studentId the authorized attempt owner's identifier
 * @param courseCohortId the authorized attempt's cohort, for resolving its roster identity
 * @param sessions the sessions of the attempt
 * @param chainVerdict the aggregate chain verdict
 * @param gaps the gaps, reconciled ones included
 * @param flags the flags
 * @param capturers the health of the capture components that reported
 * @param confidenceCounts the count per confidence label
 * @param anchors the per-day anchor status
 */
@Schema(description = "Evidence summary of an attempt")
@SuppressWarnings("PMD.CommentSize")
public record EvidenceSummaryResponse(
        @JsonProperty("attempt_id") UUID attemptId,
        @JsonProperty("student_id") String studentId,
        @JsonProperty("course_cohort_id") String courseCohortId,
        List<SessionSummaryResponse> sessions,
        @JsonProperty("chain_verdict") String chainVerdict,
        List<GapResponse> gaps,
        List<TimelineFlagResponse> flags,
        List<CapturerHealthResponse> capturers,
        @JsonProperty("confidence_counts") Map<String, Integer> confidenceCounts,
        List<AnchorResponse> anchors) {

    /**
     * Maps the domain summary to the wire response.
     * @param summary the domain summary
     * @param studentId the authorized attempt owner
     * @param courseCohortId the authorized attempt cohort
     * @return the wire response
     */
    public static EvidenceSummaryResponse from(EvidenceSummary summary, String studentId, String courseCohortId) {
        return new EvidenceSummaryResponse(summary.attemptId(), studentId, courseCohortId,
                summary.sessions().stream().map(SessionSummaryResponse::from).toList(),
                summary.chainVerdict(), summary.gaps().stream().map(GapResponse::from).toList(),
                summary.flags().stream().map(TimelineFlagResponse::from).toList(),
                summary.capturers().stream().map(CapturerHealthResponse::from).toList(),
                summary.confidenceCounts(), summary.anchors().stream().map(AnchorResponse::from).toList());
    }
}
