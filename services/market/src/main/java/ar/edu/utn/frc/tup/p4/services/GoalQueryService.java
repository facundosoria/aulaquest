package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributorsDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributorsSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalProfessorViewDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalStudentViewDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalSummaryDto;
import ar.edu.utn.frc.tup.p4.models.GoalListQuery;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.UUID;



/**
 * Read side of the collective goals of a course for its enrolled students and
 * its professors (US-9478).
 *
 * <p>Course membership and market availability are verified by the caller;
 * this service only applies what each audience may see.</p>
 */
public interface GoalQueryService {

    /**
     * Lists a filtered server page with audience visibility applied.
     *
     * @param organizationId organization the goals must belong to
     * @param courseId course cohort identifier
     * @param filter filters and ordering
     * @param studentView whether drafts must be excluded
     * @param pageable requested page and size
     * @return filtered summaries and totals
     */
    Page<GoalSummaryDto> listFiltered(UUID organizationId, String courseId, GoalListQuery filter, boolean studentView,
                                       Pageable pageable);

    /**
     * Lists the goals a student may see: every status but DRAFT, never deleted ones.
     *
     * @param organizationId organization of the caller; only its goals are listed
     * @param courseId course cohort identifier
     * @param status optional status filter; DRAFT yields an empty page
     * @param pageable page request
     * @return page of goal summaries
     */
    Page<GoalSummaryDto> listForStudent(UUID organizationId, String courseId, GoalStatus status,
                                        Pageable pageable);

    /**
     * Lists every non deleted goal of the course, drafts included.
     *
     * @param organizationId organization of the caller; only its goals are listed
     * @param courseId course cohort identifier
     * @param status optional status filter
     * @param pageable page request
     * @return page of goal summaries
     */
    Page<GoalSummaryDto> listForProfessor(UUID organizationId, String courseId, GoalStatus status,
                                          Pageable pageable);

    /**
     * Returns the student view of a goal, with the student's own contribution.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param goalId goal identifier
     * @param studentId requesting student identifier
     * @return the student view of the goal; a goal that is missing, deleted
     *         or not visible to students raises a {@code GoalNotFoundException}
     */
    GoalStudentViewDto getForStudent(UUID organizationId, String courseId, Long goalId, String studentId);

    /**
     * Returns the professor view of a goal.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param goalId goal identifier
     * @return the professor view of the goal; a goal that is missing or
     *         deleted raises a {@code GoalNotFoundException}
     */
    GoalProfessorViewDto getForProfessor(UUID organizationId, String courseId, Long goalId);

    /**
     * Lists who contributed to a goal and who did not. Only contributions with
     * confirmed coins in HELD, INCREASE_REQUESTED or CHARGED count; the
     * confirmed amount is shown only when the goal is FREE. The students who did
     * not contribute come from Cursos; when Cursos gives no list the result says
     * so and no error is raised.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param goalId goal identifier
     * @return the contributors, oldest contribution first, and the students
     *         without a contribution; a goal that is missing or deleted
     *         raises a {@code GoalNotFoundException}
     */
    GoalContributorsDto getContributors(UUID organizationId, String courseId, Long goalId);

    /**
     * Lists who contributed to a goal and how much, as its students see it
     * (DEC-048). The rows are the ones of {@link #getContributors}, oldest
     * first, with the confirmed amount also in FIXED goals and without student
     * ids; the caller's own row is marked. Names come from Cursos and are
     * {@code null} when Cursos does not answer.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param goalId goal identifier
     * @param userId identifier of the caller, to mark their own row
     * @param studentView whether the caller is a student, who may not see drafts
     * @return the contributors; a goal that is missing, deleted or hidden from
     *         students raises a {@code GoalNotFoundException}
     */
    GoalContributorsSummaryDto getContributorsSummary(UUID organizationId, String courseId, Long goalId,
                                                      String userId, boolean studentView);
}
