package com.utn.socialnotifications.chat.retention.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.retention.model.RetentionBatch;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Tracking response returned upon successfully queuing a retention batch for anonymization (HU 5/5 - T03).
 *
 * @param trackingId unique job tracking identifier for asynchronous execution in HU 5/6.
 * @param batchId target retention batch identifier.
 * @param courseId associated course identifier.
 * @param retentionClass retention regime (ACADEMIC or AI).
 * @param state intermediate state (ANONIMIZACION_EN_CURSO).
 * @param requestedBy administrator identifier who authorized the anonymization.
 * @param requestedAt timestamp when anonymization was requested.
 * @param reason stated motivation for anonymization.
 * @param message human-readable status explanation.
 */
@SuppressWarnings("PMD.CommentSize")
public record AnonymizationTrackingResponse(
        @JsonProperty("tracking_id") UUID trackingId,
        @JsonProperty("batch_id") UUID batchId,
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("retention_class") RetentionClass retentionClass,
        @JsonProperty("state") RetentionStatus state,
        @JsonProperty("requested_by") UUID requestedBy,
        @JsonProperty("requested_at") Instant requestedAt,
        @JsonProperty("reason") String reason,
        @JsonProperty("message") String message
) {

    /**
     * Factory method creating response from batch entity and tracking identifier.
     *
     * @param batch retention batch.
     * @param trackingId job tracking UUID.
     * @param message informational text.
     * @return tracking response.
     */
    public static AnonymizationTrackingResponse of(
            final RetentionBatch batch,
            final UUID trackingId,
            final String message) {
        return new AnonymizationTrackingResponse(
                trackingId,
                batch.getId(),
                batch.getCourseId(),
                batch.getRetentionClass(),
                batch.getState(),
                batch.getDecidedBy(),
                batch.getDecidedAt(),
                batch.getReason(),
                message
        );
    }
}
