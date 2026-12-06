package com.utn.socialnotifications.chat.retention.event;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Payload of the {@code chat.retention.started} domain event (HU 5/2 - T03, BR-02).
 *
 * <p>Transports identifiers, states, and timestamps only; never message content.</p>
 *
 * @param channelId channel identifier under retention.
 * @param courseId associated archived course identifier.
 * @param channelType academic channel type (STUDENT_TEACHER or TEACHER_TEACHER).
 * @param courseArchivedAt when the course was archived.
 * @param retentionStartedAt when the retention period started.
 * @param retentionExpiresAt when the retention period expires.
 * @param retentionStatus current lifecycle status (initially VIGENTE).
 * @param retentionPeriod retention period expression (e.g. "P5Y").
 * @param decisionAt timestamp when admin decision was taken (null at start).
 * @param decisionBy admin user identifier who took the decision (null at start).
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatRetentionStartedPayload(
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("channel_type") ChannelRetentionType channelType,
        @JsonProperty("course_archived_at")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant courseArchivedAt,
        @JsonProperty("retention_started_at")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant retentionStartedAt,
        @JsonProperty("retention_expires_at")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant retentionExpiresAt,
        @JsonProperty("retention_status") RetentionStatus retentionStatus,
        @JsonProperty("retention_period") String retentionPeriod,
        @JsonProperty("decision_at")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant decisionAt,
        @JsonProperty("decision_by") UUID decisionBy
) {
}
