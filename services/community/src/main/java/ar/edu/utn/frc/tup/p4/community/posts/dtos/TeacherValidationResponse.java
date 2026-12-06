package ar.edu.utn.frc.tup.p4.community.posts.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Response payload with the state of the official teacher seal after a
 * validate or unvalidate request.
 *
 * @param targetType kind of content stamped: POST or ANSWER
 * @param targetId identifier of the stamped content
 * @param isTeacherValidated whether the content carries the teacher seal now
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherValidationResponse(
        @JsonProperty("target_type")
        String targetType,

        @JsonProperty("target_id")
        UUID targetId,

        @JsonProperty("is_teacher_validated")
        boolean isTeacherValidated
) {
}
