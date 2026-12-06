package ar.edu.utn.frc.tup.p4.administration.dtos.parameters;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Historical version entry of a global parameter (US-01 / S1).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Historical record of a version of a global parameter")
public class ParameterHistoryResponseDto {

    /**
     * Version number of this historical entry.
     */
    @Schema(description = "Version number", example = "2")
    private Integer version;

    /**
     * Value in this version.
     */
    @Schema(description = "Value in this version", example = "4")
    private Object value;

    /**
     * Value in the immediate previous version, or null if it is version 1.
     */
    @Schema(description = "Value in the immediately preceding version", example = "3")
    @JsonProperty("previous_value")
    private Object previousValue;

    /**
     * Reason provided by the administrator for this change.
     */
    @Schema(description = "Reason for configuration change", example = "Adjusted after teacher feedback")
    private String reason;

    /**
     * Identifier of the user who performed the change.
     */
    @Schema(description = "Identifier of the user who performed the change", example = "admin-001")
    @JsonProperty("changed_by")
    private String changedBy;

    /**
     * Timestamp when the change was applied.
     */
    @Schema(description = "Timestamp when the change was applied")
    @JsonProperty("changed_at")
    private LocalDateTime changedAt;
}
