package ar.edu.utn.frc.tup.p4.progress.controller;

import ar.edu.utn.frc.tup.p4.progress.model.StudentLatestAttemptFilter;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.BindParam;

/**
 * Restrictions, order and page of the latest attempt per student of a challenge.
 *
 * @param studentIds students to keep, empty for every student with attempts
 * @param status states the latest attempt must be in, empty for any
 * @param sort wire value of the order, started_at_desc when absent
 * @param page zero-based page, 0 when absent
 * @param size students per page, {@link #DEFAULT_SIZE} when absent
 */
@SuppressWarnings("PMD.CommentSize")
public record StudentLatestAttemptParams(
        @Parameter(name = "student_ids", description = "Alumnos a incluir, separados por coma (hasta 100)")
        @BindParam("student_ids")
        @Size(max = StudentLatestAttemptParams.MAX_IDS)
        List<UUID> studentIds,

        @Parameter(description = "Estados del ultimo intento a incluir, separados por coma")
        List<AttemptStatus> status,

        @Parameter(description = "Orden: started_at_desc (por defecto), status, score_desc o score_asc")
        String sort,

        @Schema(description = "Pagina, desde 0", defaultValue = "0")
        @Min(0)
        Integer page,

        @Schema(description = "Alumnos por pagina, de 1 a 100", defaultValue = "20")
        @Min(1) @Max(StudentLatestAttemptParams.MAX_SIZE)
        Integer size) {

    /** Largest id list the student filter accepts. */
    static final int MAX_IDS = 100;
    /** Largest page of students. */
    static final int MAX_SIZE = 100;
    /** Page of students when none is requested. */
    static final int DEFAULT_SIZE = 20;

    /**
     * Builds the restrictions and order of this request.
     *
     * @return the normalized filter; an unknown order is rejected
     */
    StudentLatestAttemptFilter filter() {
        return StudentLatestAttemptFilter.of(studentIds, status, sort);
    }

    /**
     * Builds the page of this request.
     *
     * @return the requested page of students
     */
    Pageable pageable() {
        return PageRequest.of(page == null ? 0 : page, size == null ? DEFAULT_SIZE : size);
    }
}
