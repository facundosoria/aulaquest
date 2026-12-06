package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributorSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalContributorsSummaryDto;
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
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Contributors of a goal as its students see them: names and amounts, no ids
 * (DEC-048, which overturns D16 of DEC-029 for students).
 */
@ExtendWith(MockitoExtension.class)
class GoalContributorsSummaryQueryTest {

    private static final String COURSE_ID = "c-prog4-2026";
    private static final Long GOAL_ID = 42L;
    private static final String ME = "s-bruno";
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
        when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID,
                COURSE_ID)).thenReturn(Optional.of(GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(GOAL_ID)
                .courseId(COURSE_ID)
                .title("Proyector")
                .benefitType(GoalBenefitType.EXTERNAL)
                .contributionMode(mode)
                .fixedAmount(mode == GoalContributionMode.FIXED ? new BigDecimal("30.00") : null)
                .targetAmount(new BigDecimal("1000"))
                .status(status)
                .build()));
    }

    private void givenContributions(GoalContributionEntity... rows) {
        when(goalContributionRepository.findByOrganizationIdAndGoalIdAndStatusIn(eq(TestOrganizations.ORG_A),
                eq(GOAL_ID), any())).thenReturn(List.of(rows));
    }

    private void givenRoster(CohortStudentRoster roster) {
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID)).thenReturn(roster);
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

    private static CohortStudentRoster roster() {
        return new CohortStudentRoster(true, List.of(
                new CohortStudent("s-ana", "Ana Pérez"), new CohortStudent(ME, "Bruno Díaz")));
    }

    @Test
    @DisplayName("Lists every counted contributor oldest first, with name, amount, date and is_me")
    void listsContributorsWithNameAmountAndOwnRow() {
        givenGoal(GoalStatus.OPEN, GoalContributionMode.FREE);
        givenContributions(
                row(ME, GoalContributionStatus.CHARGED, "50.00", 2),
                row("s-ana", GoalContributionStatus.HELD, "100.00", 1));
        givenRoster(roster());

        GoalContributorsSummaryDto result = service.getContributorsSummary(TestOrganizations.ORG_A, COURSE_ID,
                GOAL_ID, ME, true);

        assertThat(result.goalId()).isEqualTo(GOAL_ID);
        assertThat(result.contributors())
                .extracting(GoalContributorSummaryDto::displayName, GoalContributorSummaryDto::amount,
                        GoalContributorSummaryDto::isMe, GoalContributorSummaryDto::contributedAt)
                .containsExactly(
                        Tuple.tuple("Ana Pérez", new BigDecimal("100.00"), false, T0.plusMinutes(1)),
                        Tuple.tuple("Bruno Díaz", new BigDecimal("50.00"), true, T0.plusMinutes(2)));
    }

    @Test
    @DisplayName("FIXED goals still show each confirmed amount")
    void fixedGoalsShowTheAmount() {
        givenGoal(GoalStatus.OPEN, GoalContributionMode.FIXED);
        givenContributions(row("s-ana", GoalContributionStatus.HELD, "30.00", 1));
        givenRoster(roster());

        GoalContributorsSummaryDto result = service.getContributorsSummary(TestOrganizations.ORG_A, COURSE_ID,
                GOAL_ID, ME, true);

        assertThat(result.contributors()).extracting(GoalContributorSummaryDto::amount)
                .containsExactly(new BigDecimal("30.00"));
    }

    @Test
    @DisplayName("Rows without confirmed coins are left out")
    void rowsWithoutConfirmedCoinsAreLeftOut() {
        givenGoal(GoalStatus.OPEN, GoalContributionMode.FREE);
        givenContributions(
                row("s-ana", GoalContributionStatus.HELD, "100.00", 1),
                row(ME, GoalContributionStatus.INCREASE_REQUESTED, "0.00", 2));
        givenRoster(roster());

        GoalContributorsSummaryDto result = service.getContributorsSummary(TestOrganizations.ORG_A, COURSE_ID,
                GOAL_ID, ME, true);

        assertThat(result.contributors()).extracting(GoalContributorSummaryDto::displayName)
                .containsExactly("Ana Pérez");
    }

    @Test
    @DisplayName("With Cursos down the rows are still listed, without names")
    void cursosDownKeepsTheRowsWithoutNames() {
        givenGoal(GoalStatus.OPEN, GoalContributionMode.FREE);
        givenContributions(row("s-ana", GoalContributionStatus.HELD, "100.00", 1));
        when(courseCohortClient.listCohortStudents(TestOrganizations.ORG_A, COURSE_ID))
                .thenThrow(new CourseServiceUnavailableException("Cursos no responde"));

        GoalContributorsSummaryDto result = service.getContributorsSummary(TestOrganizations.ORG_A, COURSE_ID,
                GOAL_ID, ME, true);

        assertThat(result.contributors()).singleElement()
                .satisfies(contributor -> {
                    assertThat(contributor.displayName()).isNull();
                    assertThat(contributor.amount()).isEqualByComparingTo("100");
                });
    }

    @Test
    @DisplayName("A draft is not found for a student, and nothing else is read")
    void draftIsNotFoundForStudents() {
        givenGoal(GoalStatus.DRAFT, GoalContributionMode.FREE);

        assertThatThrownBy(() -> service.getContributorsSummary(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, ME,
                true)).isInstanceOf(GoalNotFoundException.class);
        verifyNoInteractions(goalContributionRepository, courseCohortClient);
    }

    @Test
    @DisplayName("The professor may read a draft's summary; no row is theirs")
    void professorReadsADraft() {
        givenGoal(GoalStatus.DRAFT, GoalContributionMode.FREE);
        givenContributions();
        givenRoster(roster());

        GoalContributorsSummaryDto result = service.getContributorsSummary(TestOrganizations.ORG_A, COURSE_ID,
                GOAL_ID, "prof-smith", false);

        assertThat(result.contributors()).isEmpty();
    }

    @Test
    @DisplayName("A missing goal is not found")
    void missingGoalIsNotFound() {
        when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID,
                COURSE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getContributorsSummary(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, ME,
                true)).isInstanceOf(GoalNotFoundException.class);
    }
}
