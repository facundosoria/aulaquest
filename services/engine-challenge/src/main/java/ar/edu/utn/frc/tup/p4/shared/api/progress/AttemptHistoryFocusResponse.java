package ar.edu.utn.frc.tup.p4.shared.api.progress;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Resolution of the focused challenge deep link in an attempt history query.
 *
 * @param found whether the requested challenge exists in the filtered and sorted attempt history
 * @param page page where the challenge was found, or the served page when not found
 * @param index zero-based position inside the returned page, or -1 when not found
 */
@Schema(description = "Deep link focus resolution for a targeted challenge in attempt history")
@SuppressWarnings("PMD.CommentSize")
public record AttemptHistoryFocusResponse(
        @Schema(description = "Whether the targeted challenge exists in the filtered attempt history")
        boolean found,

        @Schema(description = "Page containing the targeted challenge, or the served page when not found")
        int page,

        @Schema(description = "Zero-based position inside the returned page, or -1 when not found")
        int index) {
}
