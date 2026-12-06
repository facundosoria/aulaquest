package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributorDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributorsDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalNonContributorDto;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotFoundException;
import ar.edu.utn.frc.tup.p4.mappers.GoalMapper;
import ar.edu.utn.frc.tup.p4.models.CohortStudent;
import ar.edu.utn.frc.tup.p4.models.CohortStudentRoster;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Contributors and non contributors of a goal for the professor (US-9478,
 * Task 9557).
 */
@ExtendWith(MockitoExtension.class)
class GoalContributorsQueryTest {

    private static final String COURSE_ID = "c-prog4-2026";
    private static final Long GOAL_ID = 42L;
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-16T12:00:00Z"), ZoneId.of("UTC"));
    private static final LocalDateTime T0 = LocalDateTime.now(CLOCK);

    @Mock
    private GoalRepository goalRepository;

    @Mock
    private GoalContributionRepository goalContributionRepository;

    @Mock
    private GoalMapper goalMapper;

    @Mock
    private CourseCohortClient courseCohortClient;

    private GoalQueryServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new GoalQueryServiceImpl(goalRepository, goalContributionRepository, goalMapper, CLOCK,
                courseCohortClient);
    }

    private void givenGoal(GoalStatus status, GoalContributionMode mode) {
        when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID)).thenReturn(Optional.of(
                GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                        .id(GOAL_ID)
                        .courseId(COURSE_ID)
                        .title("Proyector")
                        .benefitType(GoalBenefitType.EXTERNAL)
                        .contributionMode(mode)
                        .targetAmount(new BigDecimal("1000"))
                        .status(status)
                        .build()));
    }

    private void givenContributions(GoalContributionEntity... rows) {
        when(goalContributionRepository.findByOrganizationIdAndGoalIdAndStatusIn(eq(TestOrganizations.ORG_A), eq(GOAL_ID), any())).thenReturn(List.of(rows));
    }

    private static GoalContributionEntity row(String studentId, GoalContributionStatus status, String confirmed,
                                              long minutesAfterStart) {
        return GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(GOAL_ID)
                .studentId(studentId)
                .status(status)
                .confirmedAmount(new BigDecimal(confirmed))
                .pendingAmount(BigDecimal.ZERO)
                .createdAt(T0.plusMinutes(minutesAfterStart))
                .build();
    }

    private static CohortStudentRoster roster(String... idsAndNames) {
        List<CohortStudent> students = new java.util.ArrayList<>();
        for (int i = 0; i < idsAndNames.length; i += 2) {
            students.add(new CohortStudent(idsAndNames[i], idsAndNames[i + 1]));
        }
        return new CohortStudentRoster(true, students);
    }

    @Test
    @DisplayName("FREE: HELD and CHARGED contributors with confirmed coins show confirmed_amount")
    void freeContributorsCarryTheirConfirmedAmount() {
        givenGoal(GoalStatus.OPEN, GoalContributionMode.FREE);
        givenContributions(
                row("s-1", GoalContributionStatus.HELD, "100.00", 1),
                row("s-2", GoalContributionStatus.CHARGED, "250.00", 2));
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(CohortStudentRoster.unavailable());

        GoalContributorsDto result = service.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

        assertThat(result.goalId()).isEqualTo(GOAL_ID);
        assertThat(result.contributionMode()).isEqualTo(GoalContributionMode.FREE);
        assertThat(result.contributors()).extracting(GoalContributorDto::studentId, GoalContributorDto::status,
                        GoalContributorDto::confirmedAmount)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("s-1", GoalContributionStatus.HELD,
                                new BigDecimal("100.00")),
                        org.assertj.core.groups.Tuple.tuple("s-2", GoalContributionStatus.CHARGED,
                                new BigDecimal("250.00")));
    }

    @Test
    @DisplayName("FIXED: contributors appear without confirmed_amount (null in the DTO)")
    void fixedContributorsHaveNoConfirmedAmount() {
        givenGoal(GoalStatus.OPEN, GoalContributionMode.FIXED);
        givenContributions(
                row("s-1", GoalContributionStatus.HELD, "100.00", 1),
                row("s-2", GoalContributionStatus.CHARGED, "100.00", 2));
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(CohortStudentRoster.unavailable());

        GoalContributorsDto result = service.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

        assertThat(result.contributionMode()).isEqualTo(GoalContributionMode.FIXED);
        assertThat(result.contributors()).extracting(GoalContributorDto::studentId)
                .containsExactly("s-1", "s-2");
        assertThat(result.contributors()).extracting(GoalContributorDto::confirmedAmount).containsOnlyNulls();
    }

    @Test
    @DisplayName("the repository is asked for exactly HELD, INCREASE_REQUESTED and CHARGED")
    void repositoryIsAskedForExactlyTheCountingStatuses() {
        givenGoal(GoalStatus.OPEN, GoalContributionMode.FREE);
        givenContributions();
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(CohortStudentRoster.unavailable());

        service.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<GoalContributionStatus>> captor = ArgumentCaptor.forClass(Collection.class);
        verify(goalContributionRepository).findByOrganizationIdAndGoalIdAndStatusIn(eq(TestOrganizations.ORG_A), eq(GOAL_ID), captor.capture());
        assertThat(captor.getValue()).containsExactlyInAnyOrder(GoalContributionStatus.HELD,
                GoalContributionStatus.INCREASE_REQUESTED, GoalContributionStatus.CHARGED);
        assertThat(captor.getValue()).doesNotContain(GoalContributionStatus.HOLD_REQUESTED,
                GoalContributionStatus.REJECTED, GoalContributionStatus.RELEASED);
    }

    @Test
    @DisplayName("contributions with zero confirmed coins are left out even in a counting status")
    void zeroConfirmedContributionsAreLeftOut() {
        givenGoal(GoalStatus.OPEN, GoalContributionMode.FREE);
        givenContributions(
                row("s-held", GoalContributionStatus.HELD, "100.00", 1),
                row("s-zero-held", GoalContributionStatus.HELD, "0.00", 2),
                row("s-zero-increase", GoalContributionStatus.INCREASE_REQUESTED, "0.00", 3));
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(CohortStudentRoster.unavailable());

        GoalContributorsDto result = service.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

        assertThat(result.contributors()).extracting(GoalContributorDto::studentId).containsExactly("s-held");
    }

    @Test
    @DisplayName("INCREASE_REQUESTED with confirmed coins counts, with only the confirmed part")
    void increaseRequestedCountsWithTheConfirmedPartOnly() {
        givenGoal(GoalStatus.OPEN, GoalContributionMode.FREE);
        givenContributions(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(GOAL_ID)
                .studentId("s-1")
                .status(GoalContributionStatus.INCREASE_REQUESTED)
                .confirmedAmount(new BigDecimal("100.00"))
                .pendingAmount(new BigDecimal("50.00"))
                .createdAt(T0.plusMinutes(1))
                .build());
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(CohortStudentRoster.unavailable());

        GoalContributorsDto result = service.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

        assertThat(result.contributors()).hasSize(1);
        assertThat(result.contributors().get(0).status()).isEqualTo(GoalContributionStatus.INCREASE_REQUESTED);
        assertThat(result.contributors().get(0).confirmedAmount()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("contributors are ordered by contribution date, oldest first")
    void contributorsAreOrderedByCreatedAtAscending() {
        givenGoal(GoalStatus.OPEN, GoalContributionMode.FREE);
        givenContributions(
                row("s-late", GoalContributionStatus.HELD, "10.00", 30),
                row("s-first", GoalContributionStatus.HELD, "10.00", 5),
                row("s-middle", GoalContributionStatus.CHARGED, "10.00", 15));
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(CohortStudentRoster.unavailable());

        GoalContributorsDto result = service.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

        assertThat(result.contributors()).extracting(GoalContributorDto::studentId)
                .containsExactly("s-first", "s-middle", "s-late");
    }

    @Test
    @DisplayName("Cursos available: non contributors are the roster students who did not contribute")
    void nonContributorsAreTheRosterStudentsWithoutContribution() {
        givenGoal(GoalStatus.OPEN, GoalContributionMode.FREE);
        givenContributions(
                row("s-1", GoalContributionStatus.HELD, "100.00", 1),
                row("s-rejected", GoalContributionStatus.REJECTED, "0.00", 2));
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(roster(
                "s-1", "Ana Pérez", "s-2", "Luis Gómez", "s-rejected", "Marta Ruiz"));

        GoalContributorsDto result = service.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

        assertThat(result.nonContributorsAvailable()).isTrue();
        assertThat(result.contributors()).extracting(GoalContributorDto::displayName).containsExactly("Ana Pérez");
        assertThat(result.nonContributors()).extracting(GoalNonContributorDto::studentId,
                        GoalNonContributorDto::displayName)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("s-2", "Luis Gómez"),
                        org.assertj.core.groups.Tuple.tuple("s-rejected", "Marta Ruiz"));
    }

    @Test
    @DisplayName("Cursos unavailable(): no non contributors, flag false, contributors without display_name")
    void unavailableRosterGivesNoNonContributorsAndNullNames() {
        givenGoal(GoalStatus.OPEN, GoalContributionMode.FREE);
        givenContributions(row("s-1", GoalContributionStatus.HELD, "100.00", 1));
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(CohortStudentRoster.unavailable());

        GoalContributorsDto result = service.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

        assertThat(result.nonContributorsAvailable()).isFalse();
        assertThat(result.nonContributors()).isEmpty();
        assertThat(result.contributors()).hasSize(1);
        assertThat(result.contributors().get(0).displayName()).isNull();
    }

    @Test
    @DisplayName("Cursos throws CourseServiceUnavailableException: same as unavailable, nothing propagates")
    void courseServiceUnavailableIsTreatedAsUnavailableRoster() {
        givenGoal(GoalStatus.OPEN, GoalContributionMode.FREE);
        givenContributions(row("s-1", GoalContributionStatus.CHARGED, "100.00", 1));
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenThrow(new CourseServiceUnavailableException());

        GoalContributorsDto result = service.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

        assertThat(result.nonContributorsAvailable()).isFalse();
        assertThat(result.nonContributors()).isEmpty();
        assertThat(result.contributors()).extracting(GoalContributorDto::studentId).containsExactly("s-1");
        assertThat(result.contributors().get(0).displayName()).isNull();
    }

    @Test
    @DisplayName("an available roster with null students is read as empty")
    void nullStudentsAreReadAsEmpty() {
        givenGoal(GoalStatus.OPEN, GoalContributionMode.FREE);
        givenContributions(row("s-1", GoalContributionStatus.HELD, "100.00", 1));
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(new CohortStudentRoster(true, null));

        GoalContributorsDto result = service.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

        assertThat(result.nonContributorsAvailable()).isTrue();
        assertThat(result.nonContributors()).isEmpty();
        assertThat(result.contributors()).hasSize(1);
        assertThat(result.contributors().get(0).displayName()).isNull();
    }

    @Test
    @DisplayName("a null roster from the client is read as unavailable")
    void nullRosterIsReadAsUnavailable() {
        givenGoal(GoalStatus.OPEN, GoalContributionMode.FREE);
        givenContributions(row("s-1", GoalContributionStatus.HELD, "100.00", 1));
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(null);

        GoalContributorsDto result = service.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

        assertThat(result.nonContributorsAvailable()).isFalse();
        assertThat(result.nonContributors()).isEmpty();
    }

    @Test
    @DisplayName("DRAFT goal without contributions: both lists are empty")
    void draftGoalWithoutContributionsHasEmptyLists() {
        givenGoal(GoalStatus.DRAFT, GoalContributionMode.FREE);
        givenContributions();
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(CohortStudentRoster.unavailable());

        GoalContributorsDto result = service.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

        assertThat(result.contributors()).isEmpty();
        assertThat(result.nonContributors()).isEmpty();
    }

    @Test
    @DisplayName("missing, deleted or other course goal: GoalNotFoundException and no further lookups")
    void missingGoalIsNotFound() {
        when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getContributors(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                .isInstanceOf(GoalNotFoundException.class);

        verifyNoInteractions(goalContributionRepository, courseCohortClient);
    }
}
