package com.utn.socialnotifications.chat.retention.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.retention.model.ChatChannelRetentionDecisionAudit;
import com.utn.socialnotifications.chat.retention.model.RetentionDecisionAction;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Read-only audit response representing an immutable retention decision (HU 5/5 - T04, BR-01, BR-02).
 *
 * <p>Never exposes message content to comply with privacy requirement BR-02.</p>
 *
 * @param id unique audit record identifier.
 * @param decisionId correlation identifier of the decision.
 * @param courseId associated course identifier.
 * @param channelId target channel identifier.
 * @param batchId associated retention batch identifier if applicable.
 * @param action administrative decision action (e.g. EXTENDED, ANONYMIZATION_REQUESTED).
 * @param author administrator user identifier who authorized the decision.
 * @param decidedAt timestamp when the decision was executed.
 * @param reason justification reason stated by administrator.
 * @param statusBefore retention status prior to decision.
 * @param statusAfter retention status resulting from decision.
 * @param newRetentionUntil new expiration timestamp if extended.
 */
@SuppressWarnings({"PMD.CommentSize", "checkstyle:ParameterNumber"})
public record RetentionDecisionResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("decision_id") UUID decisionId,
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("batch_id") UUID batchId,
        @JsonProperty("action") RetentionDecisionAction action,
        @JsonProperty("author") UUID author,
        @JsonProperty("decided_at") Instant decidedAt,
        @JsonProperty("reason") String reason,
        @JsonProperty("status_before") RetentionStatus statusBefore,
        @JsonProperty("status_after") RetentionStatus statusAfter,
        @JsonProperty("new_retention_until") Instant newRetentionUntil
) {

    /** Prefix used when referencing batch resources. */
    private static final String BATCH_RESOURCE_PREFIX = "chat_batch:";

    /**
     * Factory method transforming audit entity into read-only response.
     *
     * @param audit source decision audit entity.
     * @return transformed decision response.
     */
    public static RetentionDecisionResponse of(final ChatChannelRetentionDecisionAudit audit) {
        UUID batchId = null;
        if (audit.getAffectedResource() != null && audit.getAffectedResource().startsWith(BATCH_RESOURCE_PREFIX)) {
            try {
                batchId = UUID.fromString(audit.getAffectedResource().substring(BATCH_RESOURCE_PREFIX.length()));
            } catch (IllegalArgumentException ignored) {
                batchId = null;
            }
        }

        return new RetentionDecisionResponse(
                audit.getId(),
                audit.getDecisionId(),
                audit.getCourseId(),
                audit.getChannelId(),
                batchId,
                audit.getAction(),
                audit.getResponsibleUserId(),
                audit.getDecidedAt(),
                audit.getReason(),
                audit.getRetentionStatusBefore(),
                audit.getRetentionStatusAfter(),
                audit.getNewRetentionExpiresAt()
        );
    }
}
