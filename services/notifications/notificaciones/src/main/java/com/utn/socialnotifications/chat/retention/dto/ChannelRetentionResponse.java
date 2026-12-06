package com.utn.socialnotifications.chat.retention.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.retention.model.ChannelRetention;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Response DTO describing the retention lifecycle and dates of an academic channel (HU 5/2 - T06).
 *
 * @param channelId unique channel identifier.
 * @param courseId associated course identifier.
 * @param channelType academic channel type.
 * @param retentionStatus current retention status.
 * @param courseArchivedAt timestamp when course was archived.
 * @param retentionStartedAt retention start timestamp.
 * @param retentionExpiresAt retention expiration timestamp.
 * @param retentionPeriod configured period expression.
 * @param warningSent whether pre-expiration warning was emitted.
 * @param warningSentAt timestamp when pre-expiration warning was emitted.
 * @param decisionAt timestamp when admin resolution was registered.
 * @param decisionBy identifier of administrator who registered the decision.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChannelRetentionResponse(
        @JsonProperty("channel_id") UUID channelId,
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("channel_type") ChannelRetentionType channelType,
        @JsonProperty("retention_status") RetentionStatus retentionStatus,
        @JsonProperty("course_archived_at") Instant courseArchivedAt,
        @JsonProperty("retention_started_at") Instant retentionStartedAt,
        @JsonProperty("retention_expires_at") Instant retentionExpiresAt,
        @JsonProperty("retention_period") String retentionPeriod,
        @JsonProperty("warning_sent") boolean warningSent,
        @JsonProperty("warning_sent_at") Instant warningSentAt,
        @JsonProperty("decision_at") Instant decisionAt,
        @JsonProperty("decision_by") UUID decisionBy
) {

    /**
     * Creates a response DTO from a domain entity.
     *
     * @param retention entity.
     * @return response DTO.
     */
    public static ChannelRetentionResponse from(final ChannelRetention retention) {
        return new ChannelRetentionResponse(
                retention.getChannelId(),
                retention.getCourseId(),
                retention.getChannelType(),
                retention.getRetentionStatus(),
                retention.getCourseArchivedAt(),
                retention.getRetentionStartedAt(),
                retention.getRetentionExpiresAt(),
                retention.getRetentionPeriod(),
                retention.isWarningSent(),
                retention.getWarningSentAt(),
                retention.getDecisionAt(),
                retention.getDecisionBy()
        );
    }
}
