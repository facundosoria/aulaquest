package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.support.TestProcessedEvents;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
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
 * US-9472 T04 part b: an {@code ITEM_CREDITED} whose
 * {@code source_reference_id} is a goal's {@code goal_ref} is resolved, with
 * its {@code student_id}, against the real {@code goal_contribution} table and
 * reaches the goal delivery port, deduplicated, instead of being ignored.
 */
@SpringBootTest
@DisplayName("item-provisioning: ITEM_CREDITED of a goal contribution reaches the goal delivery port")
class GoalItemCreditedIntegrationTest {

    private static final String COURSE_ID = "COURSE_GOAL_T04B";
    private static final String STUDENT_ID = "usr-student-t04b";
    private static final String ITEM_INSTANCE_ID = "item-inst-t04b";

    @Autowired
    private AccountingItemCreditedEventHandler accountingItemCreditedEventHandler;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private GoalContributionRepository goalContributionRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @MockitoSpyBean
    private GoalItemDeliveryEventHandler goalItemDeliveryEventHandler;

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
    @DisplayName("handle: ITEM_CREDITED with source_reference_id = goal_ref is applied to the student's contribution")
    void handle_shouldApplyGoalItemCredited_whenSourceReferenceIsTheGoalRef() {
        UUID goalRef = UUID.randomUUID();
        goalId = goalRepository.save(goal(goalRef)).getId();
        contributionId = goalContributionRepository.save(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goalId)
                .studentId(STUDENT_ID)
                .holdId("hld-goal-t04b-" + UUID.randomUUID())
                .confirmedAmount(new BigDecimal("1000.00"))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.CHARGED)
                .itemStatus(GoalItemDeliveryStatus.ITEM_REQUESTED)
                .build()).getId();
        EventEnvelope<ItemCreditedPayloadDto> credited = EventEnvelope.of(
                AccountingItemCreditedEventHandler.EVENT_TYPE_ITEM_CREDITED, "tema-08-accounting-service",
                new ItemCreditedPayloadDto(STUDENT_ID, COURSE_ID, ITEM_INSTANCE_ID, "Escudo Protector",
                        ItemType.SHIELD, goalRef.toString())).withOrganization(TestOrganizations.ORG_A);
        eventId = credited.eventId();

        accountingItemCreditedEventHandler.handle(credited);

        verify(goalItemDeliveryEventHandler).applyItemCredited(contributionId, ITEM_INSTANCE_ID);
        assertThat(TestProcessedEvents.contains(processedEventRepository, eventId)).isTrue();
        assertThat(goalContributionRepository.findById(contributionId).orElseThrow().getItemStatus())
                .isEqualTo(GoalItemDeliveryStatus.ITEM_CREDITED);
    }

    private static GoalEntity goal(UUID goalRef) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .professorId("PROF_T04B")
                .goalRef(goalRef)
                .title("Meta colectiva para la entrega del ítem")
                .benefitType(GoalBenefitType.ITEM)
                .targetAmount(new BigDecimal("1000.00"))
                .committedAmount(new BigDecimal("1000.00"))
                .confirmedAmount(new BigDecimal("1000.00"))
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(LocalDateTime.now().plusDays(7))
                .status(GoalStatus.FUNDED)
                .deleted(false)
                .build();
    }
}
