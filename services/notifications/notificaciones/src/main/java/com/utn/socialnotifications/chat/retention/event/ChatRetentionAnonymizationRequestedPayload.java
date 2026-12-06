package com.utn.socialnotifications.chat.retention.event;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Payload carried by canonical EventEnvelope for CHAT_RETENTION_ANONYMIZATION_REQUESTED events (HU 5/2 - T07).
 *
 * <p>Never carries message contents (BR-03); only aggregate identifiers, terminal status,
 * and decision metadata.</p>
 *
 * @param decisionId unique decision correlation identifier.
 * @param channelId target channel identifier.
 * @param courseId associated course identifier.
 * @param channelType academic channel type (STUDENT_TEACHER or TEACHER_TEACHER).
 * @param retentionStatus retention status after decision (ANONIMIZADO).
 * @param decisionAt timestamp when the decision was executed.
 * @param decisionBy identifier of administrator who executed the decision.
 * @param reason stated motivation or null.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatRetentionAnonymizationRequestedPayload(
        @JsonProperty("decision_id") UUID decisionId,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("channel_type") ChannelRetentionType channelType,
        @JsonProperty("retention_status") RetentionStatus retentionStatus,
        @JsonProperty("decision_at") Instant decisionAt,
        @JsonProperty("decision_by") UUID decisionBy,
        @JsonProperty("reason") String reason
) {
}
