package ar.edu.utn.frc.tup.p4.community.moderation.dtos;

import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AssignModeratorRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Request payload resolving a pending report.
 *
 * @param status resolution outcome, only {@code RESOLVED} or {@code DISMISSED}
 * @param resolutionNotes mandatory explanation left by the moderator
 */
public record ResolveReportRequest(
        @NotNull(message = "status must not be null")
        @JsonProperty("status")
        ReportStatus status,

        @NotBlank(message = "resolution_notes must not be blank")
        @Size(max = ResolveReportRequest.MAX_NOTES_LENGTH,
                message = "resolution_notes must contain at most 500 characters")
        @Pattern(regexp = AssignModeratorRequest.NO_NUL_PATTERN,
                message = "resolution_notes must not contain NUL characters")
        @JsonProperty("resolution_notes")
        String resolutionNotes
) {

    /** Longest accepted resolution note. */
    public static final int MAX_NOTES_LENGTH = 500;
}
