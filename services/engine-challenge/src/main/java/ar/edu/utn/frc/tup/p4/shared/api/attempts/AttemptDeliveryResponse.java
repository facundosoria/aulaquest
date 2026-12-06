package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Public response returned after an attempt is delivered.
 *
 * @param attemptId delivered attempt identifier
 * @param status resulting attempt status
 * @param submittedAt server-generated delivery timestamp
 * @param resolutionDurationSeconds server-calculated elapsed seconds
 */
public record AttemptDeliveryResponse(
        @JsonProperty("attempt_id")
        UUID attemptId,
        AttemptStatus status,
        @JsonProperty("submitted_at")
        LocalDateTime submittedAt,
        @JsonProperty("resolution_duration_seconds")
        Long resolutionDurationSeconds) {
}
