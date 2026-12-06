package ar.edu.utn.frc.tup.p4.progress.controller;

import ar.edu.utn.frc.tup.p4.progress.model.CourseGradeFilters;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CourseGradeRule;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseGradeScopeRequest;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.BindParam;

/**
 * Roster of a cohort grade view: the students the caller names, or one page of the inferred roster.
 *
 * @param studentIds students to include, empty for the students with attempts in the course
 * @param page zero-based page of the inferred roster, 0 when absent; ignored with {@code studentIds}
 * @param size students per page of the inferred roster, {@link CourseGradeFilters#MAX_ROSTER_PAGE_SIZE}
 *     when absent
 */
@SuppressWarnings("PMD.CommentSize")
public record RosterPageParams(
        @Parameter(name = "student_ids", description = "Alumnos a incluir, separados por coma")
        @BindParam("student_ids")
        @Size(max = CourseGradeScopeRequest.MAX_SCOPE_IDS)
        List<UUID> studentIds,

        @Schema(description = "Pagina del roster inferido, desde 0; se ignora con student_ids", defaultValue = "0")
        @Min(0)
        Integer page,

        @Schema(description = "Alumnos por pagina del roster inferido",
                defaultValue = "" + CourseGradeFilters.MAX_ROSTER_PAGE_SIZE)
        @Min(1) @Max(CourseGradeFilters.MAX_ROSTER_PAGE_SIZE)
        Integer size) {

    /**
     * Builds the filters of the request for this roster.
     *
     * @param challengeIds challenges to consider
     * @param mandatoryChallengeIds mandatory challenges reported by the caller
     * @param rule requested aggregation rule
     * @param approvalThreshold requested course threshold
     * @return the filters reading this roster
     */
    CourseGradeFilters filters(List<UUID> challengeIds, List<UUID> mandatoryChallengeIds,
            CourseGradeRule rule, Integer approvalThreshold) {
        return CourseGradeFilters.of(studentIds, challengeIds, mandatoryChallengeIds, rule, approvalThreshold)
                .withRosterPage(page == null ? 0 : page, size == null ? CourseGradeFilters.MAX_ROSTER_PAGE_SIZE : size);
    }
}
