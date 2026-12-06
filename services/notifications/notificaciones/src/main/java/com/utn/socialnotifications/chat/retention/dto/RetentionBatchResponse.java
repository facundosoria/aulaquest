package com.utn.socialnotifications.chat.retention.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.retention.model.RetentionBatch;
import com.utn.socialnotifications.chat.retention.model.RetentionDecisionAction;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Response DTO describing a retention batch awaiting or subject to administrator decision (HU 5/5 - T01, T02).
 *
 * <p>Exposes metadata: batch ID, course, channel type/category, expiration, lifecycle state,
 * pending since timestamp, waiting time, message count without message contents (BR-03), and
 * administrative resolution attributes when decided.</p>
 *
 * @param batchId unique batch identifier.
 * @param courseId associated course identifier.
 * @param channelType channel type or category description.
 * @param retentionClass retention class (ACADEMIC or AI).
 * @param retentionUntil expiration timestamp.
 * @param state lifecycle status.
 * @param pendingSince timestamp since when the batch is awaiting decision.
 * @param messageCount number of retained messages within the batch.
 * @param waitingTime human-readable waiting time (e.g. "180 días").
 * @param waitingTimeDays waiting duration in whole days.
 * @param decidedBy identifier of administrator who made the resolution decision.
 * @param decidedAt instant when the resolution decision was made.
 * @param decision decision action taken.
 * @param reason justification reason for the decision.
 * @param newRetentionUntil updated expiration instant if extended.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings({"PMD.CommentSize", "checkstyle:ParameterNumber"})
public record RetentionBatchResponse(
        @JsonProperty("batch_id") UUID batchId,
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("channel_type") String channelType,
        @JsonProperty("retention_class") RetentionClass retentionClass,
        @JsonProperty("retention_until") Instant retentionUntil,
        @JsonProperty("state") RetentionStatus state,
        @JsonProperty("pending_since") Instant pendingSince,
        @JsonProperty("message_count") long messageCount,
        @JsonProperty("waiting_time") String waitingTime,
        @JsonProperty("waiting_time_days") long waitingTimeDays,
        @JsonProperty("decided_by") UUID decidedBy,
        @JsonProperty("decided_at") Instant decidedAt,
        @JsonProperty("decision") RetentionDecisionAction decision,
        @JsonProperty("reason") String reason,
        @JsonProperty("new_retention_until") Instant newRetentionUntil
) {

    /**
     * Backward-compatible 10-parameter constructor for unresolved batches.
     *
     * @param batchId unique batch identifier.
     * @param courseId associated course identifier.
     * @param channelType channel type or category description.
     * @param retentionClass retention class.
     * @param retentionUntil expiration timestamp.
     * @param state lifecycle status.
     * @param pendingSince timestamp since awaiting decision.
     * @param messageCount number of messages.
     * @param waitingTime formatted waiting time.
     * @param waitingTimeDays waiting duration in whole days.
     */
    @SuppressWarnings({"checkstyle:ParameterNumber", "checkstyle:HiddenField"})
    public RetentionBatchResponse(
            final UUID batchId,
            final UUID courseId,
            final String channelType,
            final RetentionClass retentionClass,
            final Instant retentionUntil,
            final RetentionStatus state,
            final Instant pendingSince,
            final long messageCount,
            final String waitingTime,
            final long waitingTimeDays) {
        this(batchId, courseId, channelType, retentionClass, retentionUntil, state, pendingSince,
                messageCount, waitingTime, waitingTimeDays, null, null, null, null, null);
    }

    /**
     * Constructs a response DTO from an entity and calculated message count.
     *
     * @param batch domain batch entity.
     * @param messageCount total messages in batch.
     * @param now current instant for waiting time calculation.
     * @return response DTO.
     */
    public static RetentionBatchResponse of(
            final RetentionBatch batch,
            final long messageCount,
            final Instant now) {
        Objects.requireNonNull(batch, "batch must not be null");
        final Instant effectiveNow = (now != null) ? now : Instant.now();
        final long days;
        if (batch.getPendingSince() != null && !effectiveNow.isBefore(batch.getPendingSince())) {
            days = Duration.between(batch.getPendingSince(), effectiveNow).toDays();
        } else {
            days = 0L;
        }
        final String humanTime = (days == 1L) ? "1 día" : days + " días";

        return new RetentionBatchResponse(
                batch.getId(),
                batch.getCourseId(),
                batch.getChannelType(),
                batch.getRetentionClass(),
                batch.getRetentionUntil(),
                batch.getState(),
                batch.getPendingSince(),
                messageCount,
                humanTime,
                days,
                batch.getDecidedBy(),
                batch.getDecidedAt(),
                batch.getDecision(),
                batch.getReason(),
                batch.getNewRetentionUntil()
        );
    }
}
