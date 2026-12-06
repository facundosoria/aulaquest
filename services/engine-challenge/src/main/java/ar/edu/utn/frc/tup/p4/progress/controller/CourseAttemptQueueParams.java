package ar.edu.utn.frc.tup.p4.progress.controller;

import ar.edu.utn.frc.tup.p4.progress.model.CourseAttemptFilter;
import ar.edu.utn.frc.tup.p4.progress.model.CourseAttemptOrder;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.BindParam;

/**
 * Order and optional restrictions of the course attempt queue.
 *
 * @param sort wire value of the order, null for the newest start first
 * @param challengeIds challenges to keep, empty for no restriction
 * @param studentIds students to keep, empty for no restriction
 * @param match how both lists combine: all (default) or any
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseAttemptQueueParams(
        @Parameter(description = "Orden de los intentos; sin valor, los mas nuevos primero; "
                + "submitted_at_asc, la entrega mas antigua primero; submitted_at_desc, la mas reciente primero")
        String sort,

        @Parameter(name = "challenge_ids", description = "Desafios a incluir, separados por coma (hasta 100)")
        @BindParam("challenge_ids")
        @Size(max = CourseAttemptQueueParams.MAX_IDS)
        List<UUID> challengeIds,

        @Parameter(name = "student_ids", description = "Alumnos a incluir, separados por coma (hasta 100)")
        @BindParam("student_ids")
        @Size(max = CourseAttemptQueueParams.MAX_IDS)
        List<UUID> studentIds,

        @Parameter(description = "Combinacion de challenge_ids y student_ids: all (por defecto) o any")
        String match) {

    /** Largest id list a filter parameter accepts. */
    static final int MAX_IDS = 100;

    /**
     * Builds the restrictions of this request.
     *
     * @return the normalized filter; an unknown match value is rejected
     */
    CourseAttemptFilter filter() {
        return CourseAttemptFilter.of(challengeIds, studentIds, match);
    }

    /**
     * Builds the page of this request: sorted when an order was asked for, unsorted otherwise.
     *
     * @param page zero-based page
     * @param size rows per page
     * @return the page to read; an unknown order is rejected
     */
    Pageable pageable(int page, int size) {
        CourseAttemptOrder order = CourseAttemptOrder.fromWire(sort);
        return order == null ? PageRequest.of(page, size) : PageRequest.of(page, size, order.sort());
    }
}
