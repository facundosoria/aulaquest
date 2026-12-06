package ar.edu.utn.frc.tup.p4.reporting.dtos.notices;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/**
 * Request of a manual pedagogical notice: student, course and reason.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Manual pedagogical notice request.")
public class ManualNoticeRequestDto {

    /** Maximum length of the reason in characters. */
    public static final int REASON_MAX_LENGTH = 450;

    /** Maximum length of the course identifier. */
    public static final int COURSE_ID_MAX_LENGTH = 64;

    /** Course the student belongs to. */
    @NotBlank(message = "course_id is mandatory")
    @Size(max = COURSE_ID_MAX_LENGTH, message = "course_id must contain at most {max} characters")
    @JsonProperty("course_id")
    @Schema(description = "Course identifier", example = "COH-2026-2W2")
    private String courseId;

    /** Student who receives the notice. */
    @NotNull(message = "student_id is mandatory")
    @JsonProperty("student_id")
    @Schema(description = "Student identifier (UUID)")
    private UUID studentId;

    /** Reason typed by the teacher. */
    @NotBlank(message = "reason is mandatory")
    @Size(max = REASON_MAX_LENGTH, message = "reason must contain at most {max} characters")
    @JsonProperty("reason")
    @Schema(description = "Reason of the notice", example = "Refuerzo de practica")
    private String reason;
}
