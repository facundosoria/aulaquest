package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalProfessorViewDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalStudentViewDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.goals.GoalRewardItemDto;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.exceptions.GoalNotFoundException;
import ar.edu.utn.frc.tup.p4.mappers.GoalMapper;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.ExcessivePublicCount")
class GoalQueryServiceImplTest {

    private static final String COURSE_ID = "c-prog4-2026";
    private static final String STUDENT_ID = "usr-student-001";
    private static final Long GOAL_ID = 42L;

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-16T12:00:00Z"), ZoneId.of("UTC"));
    private static final LocalDateTime NOW = LocalDateTime.now(CLOCK);
    private static final Pageable PAGE = PageRequest.of(0, 20);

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
        org.mockito.Mockito.lenient().when(goalMapper.toSummary(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyLong())).thenCallRealMethod();
        service = new GoalQueryServiceImpl(goalRepository, goalContributionRepository, goalMapper, CLOCK,
                courseCohortClient);
    }

    private static GoalEntity goal(GoalStatus status, String target, String committed, String confirmed) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(GOAL_ID)
                .courseId(COURSE_ID)
                .professorId("prof-smith")
                .title("Proyector")
                .description("Meta del aula")
                .benefitType(GoalBenefitType.EXTERNAL)
                .contributionMode(GoalContributionMode.FREE)
                .targetAmount(new BigDecimal(target))
                .committedAmount(new BigDecimal(committed))
                .confirmedAmount(new BigDecimal(confirmed))
                .contributorsCount(3)
                .minContribution(new BigDecimal("50"))
                .closesAt(NOW.plusHours(1))
                .status(status)
                .build();
    }

    private static GoalContributionEntity contribution(String confirmed, String pending,
                                                       GoalContributionStatus status) {
        return GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(GOAL_ID)
                .studentId(STUDENT_ID)
                .confirmedAmount(new BigDecimal(confirmed))
                .pendingAmount(new BigDecimal(pending))
                .status(status)
                .build();
    }

    private GoalSummaryDto summaryOf(GoalEntity entity) {
        when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, COURSE_ID, PAGE))
                .thenReturn(new PageImpl<>(List.of(entity), PAGE, 1));
        return service.listForProfessor(TestOrganizations.ORG_A, COURSE_ID, null, PAGE).getContent().get(0);
    }

    @Nested
    @DisplayName("student listing")
    class StudentListing {

        @Test
        void includesSelectedRewardSnapshotInListing() {
            GoalEntity entity = goal(GoalStatus.OPEN, "1000", "0", "0");
            entity.setBenefitType(GoalBenefitType.ITEM);
            GoalRewardItemDto reward = GoalRewardItemDto.builder()
                    .sourceOfferId(17L)
                    .customName("Escudo del Estudiante")
                    .customDescription("Protege un intento")
                    .build();
            when(goalMapper.toRewardItem(entity)).thenReturn(reward);
            when(goalRepository.findByOrganizationIdAndCourseIdAndStatusAndDeletedFalse(TestOrganizations.ORG_A, COURSE_ID, GoalStatus.OPEN, PAGE))
                    .thenReturn(new PageImpl<>(List.of(entity), PAGE, 1));

            GoalSummaryDto result = service.listForStudent(TestOrganizations.ORG_A, COURSE_ID, GoalStatus.OPEN, PAGE)
                    .getContent().get(0);

            assertThat(result.rewardItem()).isEqualTo(reward);
            assertThat(result.rewardItem().sourceOfferId()).isEqualTo(17L);
            assertThat(result.externalBenefit()).isNull();
        }

        @Test
        @DisplayName("without filter asks for the student visible statuses and never DRAFT")
        void withoutFilterAsksForVisibleStatuses() {
            when(goalRepository.findByOrganizationIdAndCourseIdAndStatusInAndDeletedFalse(eq(TestOrganizations.ORG_A), eq(COURSE_ID), any(), eq(PAGE)))
                    .thenReturn(Page.empty(PAGE));

            service.listForStudent(TestOrganizations.ORG_A, COURSE_ID, null, PAGE);

            @SuppressWarnings("unchecked")
            ArgumentCaptor<Collection<GoalStatus>> captor = ArgumentCaptor.forClass(Collection.class);
            verify(goalRepository).findByOrganizationIdAndCourseIdAndStatusInAndDeletedFalse(eq(TestOrganizations.ORG_A), eq(COURSE_ID), captor.capture(),
                    eq(PAGE));
            assertThat(captor.getValue()).doesNotContain(GoalStatus.DRAFT)
                    .containsExactlyInAnyOrder(GoalStatus.OPEN, GoalStatus.SETTLING, GoalStatus.FUNDED,
                            GoalStatus.FORFEITING, GoalStatus.FAILED, GoalStatus.CANCELLED);
        }

        @Test
        @DisplayName("with status OPEN filters by that status")
        void withVisibleStatusFiltersByIt() {
            when(goalRepository.findByOrganizationIdAndCourseIdAndStatusAndDeletedFalse(TestOrganizations.ORG_A, COURSE_ID, GoalStatus.OPEN, PAGE))
                    .thenReturn(new PageImpl<>(List.of(goal(GoalStatus.OPEN, "1000", "0", "0")), PAGE, 1));

            Page<GoalSummaryDto> result = service.listForStudent(TestOrganizations.ORG_A, COURSE_ID, GoalStatus.OPEN, PAGE);

            assertThat(result.getContent()).hasSize(1);
            assertThat(result.getContent().get(0).status()).isEqualTo(GoalStatus.OPEN);
        }

        @Test
        @DisplayName("with status DRAFT returns an empty page without reaching the repository")
        void withDraftReturnsEmptyPage() {
            Page<GoalSummaryDto> result = service.listForStudent(TestOrganizations.ORG_A, COURSE_ID, GoalStatus.DRAFT, PAGE);

            assertThat(result.getContent()).isEmpty();
            assertThat(result.getTotalElements()).isZero();
            verifyNoInteractions(goalRepository);
        }
    }

    @Nested
    @DisplayName("professor listing")
    class ProfessorListing {

        @Test
        @DisplayName("without filter returns every non deleted goal")
        void withoutFilterReturnsEverything() {
            when(goalRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, COURSE_ID, PAGE))
                    .thenReturn(new PageImpl<>(List.of(goal(GoalStatus.DRAFT, "1000", "0", "0")), PAGE, 1));

            Page<GoalSummaryDto> result = service.listForProfessor(TestOrganizations.ORG_A, COURSE_ID, null, PAGE);

            assertThat(result.getContent()).extracting(GoalSummaryDto::status).containsExactly(GoalStatus.DRAFT);
        }

        @Test
        @DisplayName("with status DRAFT lists the drafts")
        void withDraftListsDrafts() {
            when(goalRepository.findByOrganizationIdAndCourseIdAndStatusAndDeletedFalse(TestOrganizations.ORG_A, COURSE_ID, GoalStatus.DRAFT, PAGE))
                    .thenReturn(new PageImpl<>(List.of(goal(GoalStatus.DRAFT, "1000", "0", "0")), PAGE, 1));

            Page<GoalSummaryDto> result = service.listForProfessor(TestOrganizations.ORG_A, COURSE_ID, GoalStatus.DRAFT, PAGE);

            assertThat(result.getContent()).hasSize(1);
        }
    }

    @Nested
    @DisplayName("progress percent")
    class ProgressPercent {

        @Test
        @DisplayName("2500 of 10000 is 25")
        void quarter() {
            assertThat(summaryOf(goal(GoalStatus.OPEN, "10000", "2500", "2500")).progressPercent()).isEqualTo(25);
        }

        @Test
        @DisplayName("3333 of 10000 rounds down to 33")
        void roundsDown() {
            assertThat(summaryOf(goal(GoalStatus.OPEN, "10000", "3333", "3333")).progressPercent()).isEqualTo(33);
        }

        @Test
        @DisplayName("confirmed equal to the target is 100")
        void fullyFunded() {
            assertThat(summaryOf(goal(GoalStatus.FUNDED, "10000", "10000", "10000")).progressPercent())
                    .isEqualTo(100);
        }

        @Test
        @DisplayName("uses the confirmed amount even when the committed amount is higher")
        void usesConfirmedNotCommitted() {
            assertThat(summaryOf(goal(GoalStatus.OPEN, "10000", "9000", "1000")).progressPercent()).isEqualTo(10);
        }
    }

    @Nested
    @DisplayName("remaining seconds")
    class RemainingSeconds {

        @Test
        @DisplayName("an OPEN goal closing in one hour has 3600")
        void openGoalClosingInOneHour() {
            assertThat(summaryOf(goal(GoalStatus.OPEN, "1000", "0", "0")).remainingSeconds()).isEqualTo(3600L);
        }

        @Test
        @DisplayName("an OPEN goal already past its deadline has 0")
        void openGoalPastDeadline() {
            GoalEntity entity = goal(GoalStatus.OPEN, "1000", "0", "0");
            entity.setClosesAt(NOW.minusMinutes(5));

            assertThat(summaryOf(entity).remainingSeconds()).isZero();
        }

        @Test
        @DisplayName("a FUNDED goal has 0 even with a future deadline")
        void fundedGoalHasZero() {
            assertThat(summaryOf(goal(GoalStatus.FUNDED, "1000", "1000", "1000")).remainingSeconds()).isZero();
        }
    }

    @Nested
    @DisplayName("student detail")
    class StudentDetail {

        @Test
        @DisplayName("a DRAFT goal is not found")
        void draftIsNotFound() {
            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(goal(GoalStatus.DRAFT, "1000", "0", "0")));

            assertThatThrownBy(() -> service.getForStudent(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, STUDENT_ID))
                    .isInstanceOf(GoalNotFoundException.class);
            verifyNoInteractions(goalContributionRepository);
        }

        @Test
        @DisplayName("a goal of another course or a deleted one is not found")
        void missingGoalIsNotFound() {
            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getForStudent(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, STUDENT_ID))
                    .isInstanceOf(GoalNotFoundException.class);
        }

        @Test
        @DisplayName("a FORFEITING goal is visible")
        void forfeitingIsVisible() {
            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(goal(GoalStatus.FORFEITING, "1000", "1000", "1000")));
            when(goalContributionRepository.findByOrganizationIdAndGoalIdAndStudentId(TestOrganizations.ORG_A, GOAL_ID, STUDENT_ID))
                    .thenReturn(Optional.empty());

            assertThat(service.getForStudent(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, STUDENT_ID).status())
                    .isEqualTo(GoalStatus.FORFEITING);
        }

        @Test
        @DisplayName("an OPEN goal without own contribution has an all-zero my_contribution and null status")
        void noOwnContribution() {
            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(goal(GoalStatus.OPEN, "10000", "0", "0")));
            when(goalContributionRepository.findByOrganizationIdAndGoalIdAndStudentId(TestOrganizations.ORG_A, GOAL_ID, STUDENT_ID))
                    .thenReturn(Optional.empty());

            GoalStudentViewDto view = service.getForStudent(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, STUDENT_ID);

            assertThat(view.myContribution()).isNotNull();
            assertThat(view.myContribution().confirmedAmount()).isEqualByComparingTo("0");
            assertThat(view.myContribution().pendingAmount()).isEqualByComparingTo("0");
            assertThat(view.myContribution().status()).isNull();
            assertThat(view.myContribution().remainingAllowance()).isEqualByComparingTo("10000");
        }
    }

    @Nested
    @DisplayName("remaining allowance")
    class RemainingAllowance {

        private GoalStudentViewDto viewOf(GoalEntity entity, GoalContributionEntity own) {
            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(entity));
            when(goalContributionRepository.findByOrganizationIdAndGoalIdAndStudentId(TestOrganizations.ORG_A, GOAL_ID, STUDENT_ID))
                    .thenReturn(Optional.ofNullable(own));
            return service.getForStudent(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID, STUDENT_ID);
        }

        @Test
        @DisplayName("FREE with max 2000, own confirmed 500 and pending 300 leaves 1200")
        void freeLimitedByStudentCap() {
            GoalEntity entity = goal(GoalStatus.OPEN, "10000", "800", "500");
            entity.setMaxPerStudent(new BigDecimal("2000"));

            GoalStudentViewDto view = viewOf(entity, contribution("500", "300", GoalContributionStatus.HELD));

            assertThat(view.myContribution().remainingAllowance()).isEqualByComparingTo("1200");
            assertThat(view.myContribution().confirmedAmount()).isEqualByComparingTo("500");
            assertThat(view.myContribution().pendingAmount()).isEqualByComparingTo("300");
            assertThat(view.myContribution().status()).isEqualTo(GoalContributionStatus.HELD);
        }

        @Test
        @DisplayName("my_contribution shows the last rejected increase, and null when none was recorded")
        void exposesTheLastRejectedIncrease() {
            GoalEntity entity = goal(GoalStatus.OPEN, "10000", "800", "500");
            GoalContributionEntity plain = contribution("500", "0", GoalContributionStatus.HELD);
            assertThat(viewOf(entity, plain).myContribution().lastRejectedIncrease()).isNull();

            LocalDateTime rejectedAt = LocalDateTime.of(2026, 3, 4, 10, 30);
            GoalContributionEntity own = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .goalId(GOAL_ID)
                    .studentId(STUDENT_ID)
                    .confirmedAmount(new BigDecimal("500"))
                    .pendingAmount(BigDecimal.ZERO)
                    .status(GoalContributionStatus.HELD)
                    .lastRejectedIncreaseAmount(new BigDecimal("200"))
                    .lastRejectedIncreaseReason("INSUFFICIENT_BALANCE")
                    .lastRejectedIncreaseAt(rejectedAt)
                    .build();

            assertThat(viewOf(entity, own).myContribution().lastRejectedIncrease()).satisfies(rejected -> {
                assertThat(rejected.amount()).isEqualByComparingTo("200");
                assertThat(rejected.reason()).isEqualTo("INSUFFICIENT_BALANCE");
                assertThat(rejected.rejectedAt()).isEqualTo(rejectedAt);
            });
        }

        @Test
        @DisplayName("FREE where what is left of the goal is lower than the student cap leaves the goal remainder")
        void freeLimitedByGoalRemainder() {
            GoalEntity entity = goal(GoalStatus.OPEN, "1000", "900", "900");
            entity.setMaxPerStudent(new BigDecimal("2000"));

            assertThat(viewOf(entity, null).myContribution().remainingAllowance()).isEqualByComparingTo("100");
        }

        @Test
        @DisplayName("FREE without student cap leaves the goal remainder")
        void freeWithoutCap() {
            GoalEntity entity = goal(GoalStatus.OPEN, "1000", "400", "400");
            entity.setMaxPerStudent(null);

            assertThat(viewOf(entity, null).myContribution().remainingAllowance()).isEqualByComparingTo("600");
        }

        @Test
        @DisplayName("FREE never goes negative")
        void freeNeverNegative() {
            GoalEntity entity = goal(GoalStatus.OPEN, "1000", "1000", "1000");
            entity.setMaxPerStudent(new BigDecimal("300"));

            assertThat(viewOf(entity, contribution("500", "0", GoalContributionStatus.CHARGED))
                    .myContribution().remainingAllowance()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("FIXED without contribution leaves the fixed amount")
        void fixedWithoutContribution() {
            GoalEntity entity = goal(GoalStatus.OPEN, "10000", "0", "0");
            entity.setContributionMode(GoalContributionMode.FIXED);
            entity.setFixedAmount(new BigDecimal("100"));

            assertThat(viewOf(entity, null).myContribution().remainingAllowance()).isEqualByComparingTo("100");
        }

        @Test
        @DisplayName("FIXED with a REJECTED contribution leaves the fixed amount again")
        void fixedAfterRejection() {
            GoalEntity entity = goal(GoalStatus.OPEN, "10000", "0", "0");
            entity.setContributionMode(GoalContributionMode.FIXED);
            entity.setFixedAmount(new BigDecimal("100"));

            assertThat(viewOf(entity, contribution("0", "0", GoalContributionStatus.REJECTED))
                    .myContribution().remainingAllowance()).isEqualByComparingTo("100");
        }

        @Test
        @DisplayName("FIXED where the goal has less left than the fixed amount leaves what is left")
        void fixedCappedByGoalRemainder() {
            GoalEntity entity = goal(GoalStatus.OPEN, "1000", "950", "950");
            entity.setContributionMode(GoalContributionMode.FIXED);
            entity.setFixedAmount(new BigDecimal("100"));

            assertThat(viewOf(entity, null).myContribution().remainingAllowance()).isEqualByComparingTo("50");
        }

        @Test
        @DisplayName("FIXED with a RELEASED contribution of 0 coins leaves the fixed amount, like the calculator")
        void fixedAfterReleasedWithoutCoins() {
            GoalEntity entity = goal(GoalStatus.OPEN, "10000", "0", "0");
            entity.setContributionMode(GoalContributionMode.FIXED);
            entity.setFixedAmount(new BigDecimal("100"));

            assertThat(viewOf(entity, contribution("0", "0", GoalContributionStatus.RELEASED))
                    .myContribution().remainingAllowance()).isEqualByComparingTo("100");
        }

        @Test
        @DisplayName("FIXED with a HELD contribution leaves 0")
        void fixedWithHeldContribution() {
            GoalEntity entity = goal(GoalStatus.OPEN, "10000", "100", "0");
            entity.setContributionMode(GoalContributionMode.FIXED);
            entity.setFixedAmount(new BigDecimal("100"));

            assertThat(viewOf(entity, contribution("0", "100", GoalContributionStatus.HELD))
                    .myContribution().remainingAllowance()).isEqualByComparingTo("0");
        }

        @Test
        @DisplayName("a goal that is not OPEN leaves 0")
        void notOpenLeavesZero() {
            GoalEntity entity = goal(GoalStatus.FUNDED, "1000", "1000", "1000");

            assertThat(viewOf(entity, null).myContribution().remainingAllowance()).isEqualByComparingTo("0");
        }
    }

    @Nested
    @DisplayName("professor detail")
    class ProfessorDetail {

        @Test
        @DisplayName("a DRAFT goal is visible and carries committed_amount and has_contributions")
        void draftIsVisible() {
            GoalEntity entity = goal(GoalStatus.DRAFT, "1000", "250", "100");
            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.of(entity));

            GoalProfessorViewDto view = service.getForProfessor(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID);

            assertThat(view.status()).isEqualTo(GoalStatus.DRAFT);
            assertThat(view.committedAmount()).isEqualByComparingTo("250");
            assertThat(view.hasContributions()).isTrue();
            assertThat(view.progressPercent()).isEqualTo(10);
        }

        @Test
        @DisplayName("a missing goal is not found")
        void missingGoalIsNotFound() {
            when(goalRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, GOAL_ID, COURSE_ID))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.getForProfessor(TestOrganizations.ORG_A, COURSE_ID, GOAL_ID))
                    .isInstanceOf(GoalNotFoundException.class);
        }
    }
}
