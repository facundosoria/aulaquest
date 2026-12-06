package ar.edu.utn.frc.tup.p4.shared.api.progress;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * One student row of a course grade matrix: the final grade plus one cell per challenge.
 *
 * @param studentId student the row belongs to
 * @param finalScore average of the counted scores selected by the rule, or null when nothing counts
 * @param status outcome of the student in the course
 * @param cells one cell per challenge, in the order the matrix reports them
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "One student row of a course grade matrix")
public record CourseGradeMatrixRowResponse(
        @Schema(description = "Student the row belongs to")
        @JsonProperty("student_id")
        UUID studentId,

        @Schema(description = "Average of the counted scores as a 0 to 100 percentage of each challenge's max_score, "
                + "or null when nothing counts. Per-challenge scores keep their version's max_score scale")
        @JsonProperty("final_score")
        BigDecimal finalScore,

        @Schema(description = "Outcome of the student in the course")
        CourseGradeStatus status,

        @Schema(description = "One cell per challenge, in matrix order")
        List<CourseGradeMatrixCellResponse> cells) {
}
