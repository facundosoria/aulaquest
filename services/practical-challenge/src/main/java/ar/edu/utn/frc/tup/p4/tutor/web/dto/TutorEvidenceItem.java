package ar.edu.utn.frc.tup.p4.tutor.web.dto;

import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionEntity;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskLevel;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Safe evidence projection; absent provider metadata is never fabricated.
 * @param id interaction identifier
 * @param question retained question
 * @param response validated response, or null
 * @param outcome local outcome
 * @param createdAt reservation timestamp
 * @param finishedAt finalization timestamp, or null
 * @param modality retained challenge modality
 * @param riskLevel retained pedagogical risk
 * @param requestConversationId original conversation, or null
 * @param responseConversationId validated conversation, or null
 * @param retryAfter retained quota header, or null
 * @param origin retained provider origin, or null
 * @param incidentReason retained provider incident reason, or null
 */
@SuppressWarnings("PMD.CommentSize") // Each record component requires its own Javadoc parameter tag.
public record TutorEvidenceItem(UUID id, String question, String response, TutorInteractionOutcome outcome,
        @JsonProperty("created_at") Instant createdAt, @JsonProperty("finished_at") Instant finishedAt,
        ChallengeType modality, @JsonProperty("risk_level") TutorRiskLevel riskLevel,
        @JsonProperty("request_conversation_id") String requestConversationId,
        @JsonProperty("response_conversation_id") String responseConversationId,
        @JsonProperty("retry_after") String retryAfter, String origin,
        @JsonProperty("incident_reason") String incidentReason) {
    /**
     * Maps stored evidence without exposing the JPA entity or raw failures.
     * @param row retained interaction
     * @return safe projection
     */
    public static TutorEvidenceItem from(TutorInteractionEntity row) {
        var context = row.getContext();
        return new TutorEvidenceItem(row.getId(), context.getContent(), row.getResponseMessage(), row.getOutcome(),
                row.getCreatedAt(), row.getFinishedAt(), context.getModality(), context.getRiskLevel(),
                context.getConversationId(), row.getResponseConversationId(), row.getRetryAfter(),
                row.getOrigin(), row.getIncidentReason());
    }

    /** Maps content-free chart drilldown metadata without sending any question or answer text.
     * @param row retained interaction
     * @return safe table metadata
     */
    public static TutorEvidenceItem metadata(TutorInteractionEntity row) {
        return new TutorEvidenceItem(row.getId(), null, null, row.getOutcome(), row.getCreatedAt(),
                row.getFinishedAt(), row.getContext().getModality(), row.getContext().getRiskLevel(),
                null, null, null, null, null);
    }
}
