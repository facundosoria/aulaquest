package com.utn.socialnotifications.chat.retention.event;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Payload of the {@code chat.retention.expired} domain event (HU 5/2 - T05, BR-01).
 *
 * <p>Transports identifiers, states, and timestamps only; never message content.</p>
 *
 * @param channelId channel identifier under retention.
 * @param courseId associated archived course identifier.
 * @param channelType academic channel type (STUDENT_TEACHER or TEACHER_TEACHER).
 * @param retentionStartedAt when the retention period started.
 * @param retentionExpiresAt when the retention period expired.
 * @param retentionStatus current lifecycle status (PENDIENTE_DE_DECISION).
 * @param retentionPeriod configured retention period expression (e.g. "P5Y").
 * @param expiredAt timestamp when the channel was transitioned to expired.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatRetentionExpiredPayload(
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("channel_type") ChannelRetentionType channelType,
        @JsonProperty("retention_started_at")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant retentionStartedAt,
        @JsonProperty("retention_expires_at")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant retentionExpiresAt,
        @JsonProperty("retention_status") RetentionStatus retentionStatus,
        @JsonProperty("retention_period") String retentionPeriod,
        @JsonProperty("expired_at")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant expiredAt
) {
}
