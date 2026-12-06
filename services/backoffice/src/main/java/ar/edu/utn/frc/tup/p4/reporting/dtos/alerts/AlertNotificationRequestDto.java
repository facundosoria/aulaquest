package ar.edu.utn.frc.tup.p4.reporting.dtos.alerts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;
import java.util.UUID;

/**
 * Request payload for dispatching student notifications from an internal
 * alert (S3-28 / HU23).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Payload to notify students affected by an internal alert.")
public class AlertNotificationRequestDto {

    /** Maximum length of the notification reason in characters. */
    public static final int REASON_MAX_LENGTH = 450;

    /**
     * Optional list of student identifiers to notify.
     * When omitted or empty, students in risk within the alert course
     * are notified automatically.
     */
    @JsonProperty("student_ids")
    @Schema(description = "List of student identifiers to notify. When empty, students at risk are resolved automatically.")
    private List<UUID> studentIds;

    /**
     * Optional notification reason typed by the teacher or administrator.
     * When omitted, the alert details or indicator summary are used
     * as default reason.
     */
    @Size(max = REASON_MAX_LENGTH, message = "reason must contain at most {max} characters")
    @Schema(description = "Optional custom reason for the pedagogical notice",
            example = "Academic risk alert: Prolonged inactivity")
    private String reason;
}
