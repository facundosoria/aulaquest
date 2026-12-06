package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortStudent;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCancelReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationType;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GoalNotificationRecipientResolverTest {

    private static final String COURSE_ID = "c-prog4-2026";
    private static final String PROFESSOR_ID = "prof-smith";
    private static final Long GOAL_ID = 100L;

    @Mock
    private CourseCohortClient courseCohortClient;

    @Mock
    private GoalContributionRepository goalContributionRepository;

    private GoalNotificationRecipientResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new GoalNotificationRecipientResolver(courseCohortClient, goalContributionRepository);
    }

    private GoalEntity createGoal(GoalBenefitType benefitType) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(GOAL_ID)
                .courseId(COURSE_ID)
                .professorId(PROFESSOR_ID)
                .benefitType(benefitType)
                .build();
    }

    @Test
    @DisplayName("PUBLISHED: resolves active students from Cursos and sorts them")
    void publishedResolvesStudentsFromCourse() {
        GoalEntity goal = createGoal(GoalBenefitType.ITEM);
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID))
                .thenReturn(roster("student-2", "student-1", "student-2"));

        List<String> recipients = resolver.resolveRecipients(
                goal, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED, null);

        assertThat(recipients).containsExactly("student-1", "student-2");
        verify(courseCohortClient).listCohortStudents(TestOrganizations.ORG_A, COURSE_ID);
        verify(goalContributionRepository, never()).findDistinctStudentIdsByGoalIdAndStatusIn(any(), any());
    }

    @Test
    @DisplayName("CLOSING_SOON: resolves active students from Cursos")
    void closingSoonResolvesStudentsFromCourse() {
        GoalEntity goal = createGoal(GoalBenefitType.EXTERNAL);
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID))
                .thenReturn(roster("student-3", "student-1"));

        List<String> recipients = resolver.resolveRecipients(
                goal, GoalNotificationType.COLLECTIVE_GOAL_CLOSING_SOON, null);

        assertThat(recipients).containsExactly("student-1", "student-3");
    }

    @Test
    @DisplayName("FUNDED with ITEM benefit: includes contributors and professor, not course students")
    void fundedWithItemIncludesContributorsAndProfessor() {
        GoalEntity goal = createGoal(GoalBenefitType.ITEM);
        when(goalContributionRepository.findDistinctStudentIdsByGoalIdAndStatusIn(
                eq(GOAL_ID), eq(GoalNotificationRecipientResolver.CONTRIBUTOR_STATUSES)))
                .thenReturn(List.of("student-10", "student-5"));

        List<String> recipients = resolver.resolveRecipients(
                goal, GoalNotificationType.COLLECTIVE_GOAL_FUNDED, null);

        assertThat(recipients).containsExactly("prof-smith", "student-10", "student-5");
        verify(courseCohortClient, never()).listCohortStudents(any(), any());
    }

    @Test
    @DisplayName("FUNDED with EXTERNAL benefit: includes contributors, professor, and course students")
    void fundedWithExternalIncludesContributorsProfessorAndCourseStudents() {
        GoalEntity goal = createGoal(GoalBenefitType.EXTERNAL);
        when(goalContributionRepository.findDistinctStudentIdsByGoalIdAndStatusIn(
                eq(GOAL_ID), eq(GoalNotificationRecipientResolver.CONTRIBUTOR_STATUSES)))
                .thenReturn(List.of("student-1", "student-2"));
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID))
                .thenReturn(roster("student-2", "student-3"));

        List<String> recipients = resolver.resolveRecipients(
                goal, GoalNotificationType.COLLECTIVE_GOAL_FUNDED, null);

        assertThat(recipients).containsExactly("prof-smith", "student-1", "student-2", "student-3");
    }

    @Test
    @DisplayName("FAILED: includes contributors and professor")
    void failedIncludesContributorsAndProfessor() {
        GoalEntity goal = createGoal(GoalBenefitType.ITEM);
        when(goalContributionRepository.findDistinctStudentIdsByGoalIdAndStatusIn(
                eq(GOAL_ID), eq(GoalNotificationRecipientResolver.CONTRIBUTOR_STATUSES)))
                .thenReturn(List.of("student-1"));

        List<String> recipients = resolver.resolveRecipients(
                goal, GoalNotificationType.COLLECTIVE_GOAL_FAILED, null);

        assertThat(recipients).containsExactly("prof-smith", "student-1");
        verify(courseCohortClient, never()).listCohortStudents(any(), any());
    }

    @Test
    @DisplayName("PUBLISHED: excludes professor even if returned as a student by Cursos")
    void publishedExcludesProfessorEvenIfReturnedByCourse() {
        GoalEntity goal = createGoal(GoalBenefitType.ITEM);
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID))
                .thenReturn(roster(PROFESSOR_ID, "student-1", "student-2"));

        List<String> recipients = resolver.resolveRecipients(
                goal, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED, null);

        assertThat(recipients).containsExactly("student-1", "student-2");
        assertThat(recipients).doesNotContain(PROFESSOR_ID);
    }

    @Test
    @DisplayName("CLOSING_SOON: excludes professor even if returned as a student by Cursos")
    void closingSoonExcludesProfessorEvenIfReturnedByCourse() {
        GoalEntity goal = createGoal(GoalBenefitType.ITEM);
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID))
                .thenReturn(roster(PROFESSOR_ID, "student-1"));

        List<String> recipients = resolver.resolveRecipients(
                goal, GoalNotificationType.COLLECTIVE_GOAL_CLOSING_SOON, null);

        assertThat(recipients).containsExactly("student-1");
        assertThat(recipients).doesNotContain(PROFESSOR_ID);
    }

    @Test
    @DisplayName("CANCELLED with PROFESSOR: includes contributors, excludes professor")
    void cancelledWithProfessorExcludesProfessor() {
        GoalEntity goal = createGoal(GoalBenefitType.ITEM);
        when(goalContributionRepository.findDistinctStudentIdsByGoalIdAndStatusIn(
                eq(GOAL_ID), eq(GoalNotificationRecipientResolver.CONTRIBUTOR_STATUSES)))
                .thenReturn(List.of("student-1", "student-2"));

        List<String> recipients = resolver.resolveRecipients(
                goal, GoalNotificationType.COLLECTIVE_GOAL_CANCELLED, GoalCancelReason.PROFESSOR);

        assertThat(recipients).containsExactly("student-1", "student-2");
        assertThat(recipients).doesNotContain(PROFESSOR_ID);
    }

    @Test
    @DisplayName("CANCELLED with PROFESSOR: excludes professor even if listed as contributor")
    void cancelledWithProfessorExcludesProfessorEvenIfContributor() {
        GoalEntity goal = createGoal(GoalBenefitType.ITEM);
        when(goalContributionRepository.findDistinctStudentIdsByGoalIdAndStatusIn(
                eq(GOAL_ID), eq(GoalNotificationRecipientResolver.CONTRIBUTOR_STATUSES)))
                .thenReturn(List.of(PROFESSOR_ID, "student-1", "student-2"));

        List<String> recipients = resolver.resolveRecipients(
                goal, GoalNotificationType.COLLECTIVE_GOAL_CANCELLED, GoalCancelReason.PROFESSOR);

        assertThat(recipients).containsExactly("student-1", "student-2");
        assertThat(recipients).doesNotContain(PROFESSOR_ID);
    }

    @Test
    @DisplayName("CANCELLED with COURSE_ARCHIVED: includes contributors and professor")
    void cancelledWithCourseArchivedIncludesProfessor() {
        GoalEntity goal = createGoal(GoalBenefitType.ITEM);
        when(goalContributionRepository.findDistinctStudentIdsByGoalIdAndStatusIn(
                eq(GOAL_ID), eq(GoalNotificationRecipientResolver.CONTRIBUTOR_STATUSES)))
                .thenReturn(List.of("student-1"));

        List<String> recipients = resolver.resolveRecipients(
                goal, GoalNotificationType.COLLECTIVE_GOAL_CANCELLED, GoalCancelReason.COURSE_ARCHIVED);

        assertThat(recipients).containsExactly("prof-smith", "student-1");
    }

    @Test
    @DisplayName("CANCELLED with COURSE_ARCHIVED: deduplicates professor if also contributor")
    void cancelledWithCourseArchivedDeduplicatesProfessorWhenAlsoContributor() {
        GoalEntity goal = createGoal(GoalBenefitType.ITEM);
        when(goalContributionRepository.findDistinctStudentIdsByGoalIdAndStatusIn(
                eq(GOAL_ID), eq(GoalNotificationRecipientResolver.CONTRIBUTOR_STATUSES)))
                .thenReturn(List.of(PROFESSOR_ID, "student-1"));

        List<String> recipients = resolver.resolveRecipients(
                goal, GoalNotificationType.COLLECTIVE_GOAL_CANCELLED, GoalCancelReason.COURSE_ARCHIVED);

        assertThat(recipients).containsExactly("prof-smith", "student-1");
    }

    @Test
    @DisplayName("FUNDED: preserves professor even if professor also contributed as student")
    void fundedPreservesProfessorWhenAlsoContributor() {
        GoalEntity goal = createGoal(GoalBenefitType.ITEM);
        when(goalContributionRepository.findDistinctStudentIdsByGoalIdAndStatusIn(
                eq(GOAL_ID), eq(GoalNotificationRecipientResolver.CONTRIBUTOR_STATUSES)))
                .thenReturn(List.of(PROFESSOR_ID, "student-1"));

        List<String> recipients = resolver.resolveRecipients(
                goal, GoalNotificationType.COLLECTIVE_GOAL_FUNDED, null);

        assertThat(recipients).containsExactly("prof-smith", "student-1");
    }

    @Test
    @DisplayName("PUBLISHED: a null roster from Cursos raises CourseServiceUnavailableException, not an empty list")
    void publishedWithNullRosterThrowsUnavailable() {
        GoalEntity goal = createGoal(GoalBenefitType.ITEM);
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(null);

        assertThatThrownBy(() -> resolver.resolveRecipients(
                goal, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED, null))
                .isInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    @DisplayName("CLOSING_SOON: an unavailable roster raises CourseServiceUnavailableException, not an empty list")
    void closingSoonWithUnavailableRosterThrowsUnavailable() {
        GoalEntity goal = createGoal(GoalBenefitType.ITEM);
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(CohortStudentRoster.unavailable());

        assertThatThrownBy(() -> resolver.resolveRecipients(
                goal, GoalNotificationType.COLLECTIVE_GOAL_CLOSING_SOON, null))
                .isInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    @DisplayName("FUNDED (EXTERNAL): an unavailable roster raises CourseServiceUnavailableException, "
            + "so a partial list is never notified")
    void fundedExternalWithUnavailableRosterThrowsUnavailable() {
        GoalEntity goal = createGoal(GoalBenefitType.EXTERNAL);
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(CohortStudentRoster.unavailable());

        assertThatThrownBy(() -> resolver.resolveRecipients(
                goal, GoalNotificationType.COLLECTIVE_GOAL_FUNDED, null))
                .isInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    @DisplayName("an available roster with null students adds no cohort recipients")
    void availableRosterWithNullStudentsAddsNoRecipients() {
        GoalEntity goal = createGoal(GoalBenefitType.ITEM);
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(new CohortStudentRoster(true, null));

        List<String> recipients = resolver.resolveRecipients(
                goal, GoalNotificationType.COLLECTIVE_GOAL_PUBLISHED, null);

        assertThat(recipients).isEmpty();
    }

    private static CohortStudentRoster roster(String... ids) {
        return new CohortStudentRoster(true,
                Arrays.stream(ids).map(id -> new CohortStudent(id, null)).toList());
    }
}
