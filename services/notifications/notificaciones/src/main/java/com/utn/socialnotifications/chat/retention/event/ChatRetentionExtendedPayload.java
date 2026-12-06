package com.utn.socialnotifications.chat.retention.event;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Payload carried by canonical EventEnvelope for CHAT_RETENTION_EXTENDED events (HU 5/2 - T07).
 *
 * <p>Never carries message contents (BR-03); only aggregate identifiers, extension parameters,
 * and decision metadata.</p>
 *
 * @param decisionId unique decision correlation identifier.
 * @param channelId target channel identifier.
 * @param courseId associated course identifier.
 * @param channelType academic channel type (STUDENT_TEACHER or TEACHER_TEACHER).
 * @param previousRetentionExpiresAt expiration instant before extension.
 * @param newRetentionExpiresAt updated expiration instant after extension.
 * @param newRetentionPeriod updated retention period expression (e.g. "P1Y", "P5Y").
 * @param retentionStatus retention status after decision.
 * @param decisionAt timestamp when the decision was executed.
 * @param decisionBy identifier of administrator who executed the decision.
 * @param reason stated motivation or null.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatRetentionExtendedPayload(
        @JsonProperty("decision_id") UUID decisionId,
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("channel_type") ChannelRetentionType channelType,
        @JsonProperty("previous_retention_expires_at") Instant previousRetentionExpiresAt,
        @JsonProperty("new_retention_expires_at") Instant newRetentionExpiresAt,
        @JsonProperty("new_retention_period") String newRetentionPeriod,
        @JsonProperty("retention_status") RetentionStatus retentionStatus,
        @JsonProperty("decision_at") Instant decisionAt,
        @JsonProperty("decision_by") UUID decisionBy,
        @JsonProperty("reason") String reason
) {
}
