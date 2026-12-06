package ar.edu.utn.frc.tup.p4.community.moderation.dtos;

import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AssignModeratorRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportReason;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * Request payload for reporting a piece of content.
 *
 * @param targetType kind of reported content: POST, ANSWER, COMMENT or AGENT_NOTE
 * @param targetId identifier of the reported content
 * @param reason report reason
 * @param description free text detail, mandatory when reason is OTHER
 */
public record CreateReportRequest(
        @NotNull(message = "target_type must not be null")
        @JsonProperty("target_type")
        ReportTargetType targetType,

        @NotNull(message = "target_id must not be null")
        @JsonProperty("target_id")
        UUID targetId,

        @NotNull(message = "reason must not be null")
        @JsonProperty("reason")
        ReportReason reason,

        @Size(max = CreateReportRequest.MAX_DESCRIPTION_LENGTH,
                message = "description must contain at most 500 characters")
        @Pattern(regexp = AssignModeratorRequest.NO_NUL_PATTERN,
                message = "description must not contain NUL characters")
        @JsonProperty("description")
        String description
) {

    /** Longest accepted report description, the same limit the report form enforces. */
    public static final int MAX_DESCRIPTION_LENGTH = 500;
}
