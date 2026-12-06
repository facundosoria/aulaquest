package ar.edu.utn.frc.tup.p4.progress.controller;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.BindParam;

/**
 * Students of the grade summary: the ones the caller names, or the whole cohort against an enrolled count.
 *
 * @param studentIds students to answer for, empty for the students with attempts in the course
 * @param enrolledCount students enrolled in the course; the ones without attempts count as not started,
 *     ignored with {@code studentIds}
 */
@SuppressWarnings("PMD.CommentSize")
public record GradeSummaryScopeParams(
        @Parameter(name = "student_ids", description = "Alumnos a incluir, separados por coma (hasta 2000)")
        @BindParam("student_ids")
        @Size(max = GradeSummaryScopeParams.MAX_STUDENT_IDS)
        List<UUID> studentIds,

        @Parameter(name = "enrolled_count",
                description = "Alumnos inscriptos en el curso; los que no tienen intentos cuentan como no iniciados. "
                        + "Se ignora con student_ids")
        @BindParam("enrolled_count")
        @Min(0)
        Integer enrolledCount) {

    /** Largest explicit student list of the summary; it is read in blocks of one roster page. */
    public static final int MAX_STUDENT_IDS = 2000;
}
