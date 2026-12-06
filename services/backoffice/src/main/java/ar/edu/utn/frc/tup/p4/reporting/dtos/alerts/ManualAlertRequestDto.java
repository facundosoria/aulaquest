package ar.edu.utn.frc.tup.p4.reporting.dtos.alerts;

import ar.edu.utn.frc.tup.p4.reporting.entities.ManualAlert;
import ar.edu.utn.frc.tup.p4.reporting.entities.ManualAlertRecipients;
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

import java.util.List;
import java.util.UUID;

/**
 * Request of a manual alert: course, title, message and who receives it (#11865).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Manual alert for students of one course.")
public class ManualAlertRequestDto {

    /** Course whose students receive the alert. */
    @NotBlank(message = "course_id is mandatory")
    @Size(max = ManualAlert.IDENTIFIER_LENGTH, message = "course_id must contain at most {max} characters")
    @JsonProperty("course_id")
    @Schema(description = "Course identifier", example = "COH-2026-2W2")
    private String courseId;

    /** Names the alert in the Backoffice list; students do not receive it. */
    @NotBlank(message = "title is mandatory")
    @Size(max = ManualAlert.TITLE_MAX_LENGTH, message = "title must contain at most {max} characters")
    @Schema(description = "Title shown in the Backoffice alert list (students receive only the message)",
            example = "Midterm 1 retake")
    private String title;

    /** Text every recipient receives as the notice body. */
    @NotBlank(message = "message is mandatory")
    @Size(max = ManualAlert.MESSAGE_MAX_LENGTH, message = "message must contain at most {max} characters")
    @Schema(description = "Notice body each student receives", example = "The retake is on Monday 27 at 18:00.")
    private String message;

    /** Whether the whole course or the students in {@code studentIds} receive it. */
    @NotNull(message = "recipients is mandatory")
    @Schema(description = "ALL_COURSE (every enrolled student) or SELECTED (the student_ids)")
    private ManualAlertRecipients recipients;

    /** Students who receive it when {@code recipients} is SELECTED; empty otherwise. */
    @Size(max = ManualAlert.MAX_SELECTED_STUDENTS, message = "student_ids must contain at most {max} students")
    @JsonProperty("student_ids")
    @Schema(description = "Students to notify, required and only allowed with SELECTED")
    private List<@NotNull(message = "student_ids must not contain null values") UUID> studentIds;
}
