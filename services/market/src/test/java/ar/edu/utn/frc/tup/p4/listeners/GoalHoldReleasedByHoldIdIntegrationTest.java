package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.support.TestProcessedEvents;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

/**
 * US-9472 T05, BDD 2: a {@code HOLD_RELEASED} that Accounting sends without
 * {@code correlation_id} when it deactivates a contributor's account is
 * resolved by its {@code hold_id} against the real {@code goal_contribution}
 * table and reaches the goal port, deduplicated, instead of being ignored.
 */
@SpringBootTest
@DisplayName("bank-hold: an uncorrelated HOLD_RELEASED of a contribution reaches the goal port")
class GoalHoldReleasedByHoldIdIntegrationTest {

    private static final String COURSE_ID = "COURSE_GOAL_T05";

    @Autowired
    private AccountingHoldEventHandler accountingHoldEventHandler;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private GoalContributionRepository goalContributionRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @MockitoSpyBean
    private GoalHoldEventHandler goalHoldEventHandler;

    private Long goalId;
    private Long contributionId;
    private UUID eventId;

    @AfterEach
    void cleanUp() {
        if (eventId != null) {
            TestProcessedEvents.delete(processedEventRepository, eventId);
        }
        if (contributionId != null) {
            goalContributionRepository.deleteById(contributionId);
        }
        if (goalId != null) {
            goalRepository.deleteById(goalId);
        }
    }

    @Test
    @DisplayName("handle: HOLD_RELEASED with ACCOUNT_DEACTIVATED and no correlation_id is applied to the contribution")
    void handle_shouldApplyGoalHoldReleased_whenContributorAccountIsDeactivated() {
        String holdId = "hld-goal-t05-" + UUID.randomUUID();
        goalId = goalRepository.save(goal()).getId();
        contributionId = goalContributionRepository.save(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goalId)
                .studentId("usr-student-t05")
                .holdId(holdId)
                .confirmedAmount(new BigDecimal("100.00"))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build()).getId();
        EventEnvelope<HoldEventDto> released = EventEnvelope.of("HOLD_RELEASED", "tema-08-accounting-service",
                new HoldEventDto(null, holdId, null, null, null, null)).withOrganization(TestOrganizations.ORG_A);
        eventId = released.eventId();

        accountingHoldEventHandler.handle(released);

        verify(goalHoldEventHandler).applyHoldReleased(contributionId, holdId);
        assertThat(TestProcessedEvents.contains(processedEventRepository, eventId)).isTrue();

        GoalEntity updatedGoal = goalRepository.findById(goalId).orElseThrow();
        assertThat(updatedGoal.getStatus()).isEqualTo(GoalStatus.OPEN);
        assertThat(updatedGoal.getConfirmedAmount()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(updatedGoal.getCommittedAmount()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(updatedGoal.getContributorsCount()).isEqualTo(0);

        GoalContributionEntity updatedContribution = goalContributionRepository.findById(contributionId).orElseThrow();
        assertThat(updatedContribution.getStatus()).isEqualTo(GoalContributionStatus.RELEASED);
    }

    @Test
    @DisplayName("handle: HOLD_EXPIRED with no correlation_id is applied to the contribution")
    void handle_shouldApplyGoalHoldExpired_whenHoldExpires() {
        String holdId = "hld-goal-t05-exp-" + UUID.randomUUID();
        goalId = goalRepository.save(goal()).getId();
        contributionId = goalContributionRepository.save(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goalId)
                .studentId("usr-student-t05-exp")
                .holdId(holdId)
                .confirmedAmount(new BigDecimal("100.00"))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build()).getId();
        EventEnvelope<HoldEventDto> expired = EventEnvelope.of("HOLD_EXPIRED", "tema-08-accounting-service",
                new HoldEventDto(null, holdId, null, null, null, null)).withOrganization(TestOrganizations.ORG_A);
        eventId = expired.eventId();

        accountingHoldEventHandler.handle(expired);

        verify(goalHoldEventHandler).applyHoldExpired(contributionId, holdId);
        assertThat(TestProcessedEvents.contains(processedEventRepository, eventId)).isTrue();

        GoalEntity updatedGoal = goalRepository.findById(goalId).orElseThrow();
        assertThat(updatedGoal.getStatus()).isEqualTo(GoalStatus.OPEN);
        assertThat(updatedGoal.getConfirmedAmount()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(updatedGoal.getCommittedAmount()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(updatedGoal.getContributorsCount()).isEqualTo(0);

        GoalContributionEntity updatedContribution = goalContributionRepository.findById(contributionId)
                .orElseThrow();
        assertThat(updatedContribution.getStatus()).isEqualTo(GoalContributionStatus.RELEASED);
    }

    private static GoalEntity goal() {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .professorId("PROF_T05")
                .goalRef(UUID.randomUUID())
                .title("Meta colectiva para la baja de un aportante")
                .benefitType(GoalBenefitType.ITEM)
                .targetAmount(new BigDecimal("1000.00"))
                .committedAmount(new BigDecimal("100.00"))
                .confirmedAmount(new BigDecimal("100.00"))
                .contributorsCount(1)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(LocalDateTime.now().plusDays(7))
                .status(GoalStatus.OPEN)
                .deleted(false)
                .build();
    }
}
