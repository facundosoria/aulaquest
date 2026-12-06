package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortStudent;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCancelReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationType;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Resolver determining the recipient user identifiers for collective
 * goal notifications according to the event type and business dispatch
 * rules (US-9479 T02 / Task-9560).
 */
@Component
@RequiredArgsConstructor
public class GoalNotificationRecipientResolver {

    /**
     * Contribution statuses qualifying as aportantes: HELD,
     * INCREASE_REQUESTED, CHARGED, RELEASED.
     */
    public static final Set<GoalContributionStatus> CONTRIBUTOR_STATUSES = Set.of(
            GoalContributionStatus.HELD,
            GoalContributionStatus.INCREASE_REQUESTED,
            GoalContributionStatus.CHARGED,
            GoalContributionStatus.RELEASED
    );

    /**
     * Client to list enrolled active students from Cursos microservice.
     */
    private final CourseCohortClient courseCohortClient;

    /**
     * Repository for querying goal contributions.
     */
    private final GoalContributionRepository goalContributionRepository;

    /**
     * Resolves the list of recipient user IDs for the given goal notification.
     *
     * @param goal collective goal entity
     * @param eventType notification event type
     * @param cancelReason cancellation reason if event is CANCELLED, null otherwise
     * @return deduplicated and stably sorted list of recipient user identifiers
     */
    public List<String> resolveRecipients(
            GoalEntity goal, GoalNotificationType eventType, GoalCancelReason cancelReason) {
        Set<String> recipients = new HashSet<>();

        switch (eventType) {
            case COLLECTIVE_GOAL_PUBLISHED, COLLECTIVE_GOAL_CLOSING_SOON -> {
                resolvePublishedOrClosingSoon(goal.getOrganizationId(), goal.getCourseId(), recipients);
                excludeProfessor(goal.getProfessorId(), recipients);
            }
            case COLLECTIVE_GOAL_FUNDED ->
                    resolveFunded(goal, recipients);
            case COLLECTIVE_GOAL_FAILED ->
                    resolveFailed(goal, recipients);
            case COLLECTIVE_GOAL_CANCELLED ->
                    resolveCancelled(goal, cancelReason, recipients);
            default -> { }
        }

        return recipients.stream()
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .sorted()
                .toList();
    }

    /**
     * Resolves active cohort students for PUBLISHED or CLOSING_SOON events.
     *
     * @param organizationId organization of the goal, the one of the notice
     * @param courseId course cohort identifier
     * @param recipients destination recipient set
     */
    private void resolvePublishedOrClosingSoon(UUID organizationId, String courseId, Set<String> recipients) {
        CohortStudentRoster roster = courseCohortClient.listCohortStudents(organizationId, courseId);
        if (roster == null || !roster.available()) {
            throw new CourseServiceUnavailableException(
                    "Cursos no entregó la lista de alumnos del curso " + courseId);
        }
        if (roster.students() != null) {
            roster.students().stream().map(CohortStudent::studentId).forEach(recipients::add);
        }
    }

    /**
     * Resolves contributors, professor, and cohort students (if EXTERNAL)
     * for FUNDED events.
     *
     * @param goal collective goal entity
     * @param recipients destination recipient set
     */
    private void resolveFunded(GoalEntity goal, Set<String> recipients) {
        addContributors(goal.getId(), recipients);
        addProfessor(goal.getProfessorId(), recipients);
        if (goal.getBenefitType() == GoalBenefitType.EXTERNAL) {
            resolvePublishedOrClosingSoon(goal.getOrganizationId(), goal.getCourseId(), recipients);
        }
    }

    /**
     * Resolves contributors and professor for FAILED events.
     *
     * @param goal collective goal entity
     * @param recipients destination recipient set
     */
    private void resolveFailed(GoalEntity goal, Set<String> recipients) {
        addContributors(goal.getId(), recipients);
        addProfessor(goal.getProfessorId(), recipients);
    }

    /**
     * Resolves contributors and optionally professor for CANCELLED events.
     *
     * @param goal collective goal entity
     * @param cancelReason cancellation reason
     * @param recipients destination recipient set
     */
    private void resolveCancelled(GoalEntity goal, GoalCancelReason cancelReason, Set<String> recipients) {
        addContributors(goal.getId(), recipients);
        if (cancelReason == GoalCancelReason.COURSE_ARCHIVED) {
            addProfessor(goal.getProfessorId(), recipients);
        } else {
            excludeProfessor(goal.getProfessorId(), recipients);
        }
    }

    /**
     * Removes professor identifier from the recipient set if present.
     *
     * @param professorId professor identifier
     * @param recipients destination recipient set
     */
    private void excludeProfessor(String professorId, Set<String> recipients) {
        if (professorId != null && !professorId.isBlank()) {
            recipients.remove(professorId);
        }
    }

    /**
     * Adds distinct contributors for the given goal ID.
     *
     * @param goalId collective goal identifier
     * @param recipients destination recipient set
     */
    private void addContributors(Long goalId, Set<String> recipients) {
        recipients.addAll(goalContributionRepository.findDistinctStudentIdsByGoalIdAndStatusIn(
                goalId, CONTRIBUTOR_STATUSES));
    }

    /**
     * Adds professor identifier if present and non-blank.
     *
     * @param professorId professor identifier
     * @param recipients destination recipient set
     */
    private void addProfessor(String professorId, Set<String> recipients) {
        if (professorId != null && !professorId.isBlank()) {
            recipients.add(professorId);
        }
    }
}
