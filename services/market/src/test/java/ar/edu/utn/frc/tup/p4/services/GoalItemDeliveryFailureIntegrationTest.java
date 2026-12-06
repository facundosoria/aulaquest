package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestProcessedEvents;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingItemCreditFailedEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.AccountingItemCreditedEventHandler;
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
import ar.edu.utn.frc.tup.p4.services.impl.GoalItemDeliveryMetrics;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * US-9474 T04: the failures of a goal's item delivery against the real
 * {@code goal_contribution} table. The deadline sweep fails only the overdue
 * deliveries, a late {@code ITEM_CREDITED} corrects one, and an
 * {@code ITEM_CREDIT_FAILED} with a {@code goal_ref} fails the student's
 * contribution.
 */
@SpringBootTest
@DisplayName("goal-settlement: a goal item delivery fails by deadline or by Accounting")
class GoalItemDeliveryFailureIntegrationTest {

    private static final String COURSE_ID = "COURSE_GOAL_T9538";

    @Autowired
    private GoalItemDeliveryTimeoutService goalItemDeliveryTimeoutService;

    @Autowired
    private AccountingItemCreditedEventHandler accountingItemCreditedEventHandler;

    @Autowired
    private AccountingItemCreditFailedEventHandler accountingItemCreditFailedEventHandler;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private GoalContributionRepository goalContributionRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private MeterRegistry meterRegistry;

    private final List<Long> goalIds = new ArrayList<>();
    private final List<Long> contributionIds = new ArrayList<>();
    private final List<UUID> eventIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        eventIds.forEach(id -> TestProcessedEvents.delete(processedEventRepository, id));
        contributionIds.forEach(goalContributionRepository::deleteById);
        goalIds.forEach(goalRepository::deleteById);
    }

    @Test
    @DisplayName("the sweep fails the overdue delivery only; a late ITEM_CREDITED then corrects it")
    void overdueDeliveryFailsAndALateCreditCorrectsIt() {
        UUID goalRef = UUID.randomUUID();
        Long goalId = goal(goalRef);
        Long overdue = requested(goalId, "usr-student-overdue", LocalDateTime.now().minusHours(2));
        Long fresh = requested(goalId, "usr-student-fresh", LocalDateTime.now());
        double before = failures(GoalItemDeliveryMetrics.CAUSE_TIMEOUT);

        goalItemDeliveryTimeoutService.failOverdueDeliveries();

        assertThat(itemStatus(overdue)).isEqualTo(GoalItemDeliveryStatus.ITEM_FAILED);
        assertThat(itemStatus(fresh)).isEqualTo(GoalItemDeliveryStatus.ITEM_REQUESTED);
        assertThat(failures(GoalItemDeliveryMetrics.CAUSE_TIMEOUT)).isEqualTo(before + 1);

        goalItemDeliveryTimeoutService.failOverdueDeliveries();
        assertThat(failures(GoalItemDeliveryMetrics.CAUSE_TIMEOUT)).isEqualTo(before + 1);

        EventEnvelope<ItemCreditedPayloadDto> credited = EventEnvelope.of(
                AccountingItemCreditedEventHandler.EVENT_TYPE_ITEM_CREDITED, "tema-08-accounting-service",
                new ItemCreditedPayloadDto("usr-student-overdue", COURSE_ID, "item-inst-late", "Escudo",
                        ItemType.SHIELD, goalRef.toString())).withOrganization(TestOrganizations.ORG_A);
        eventIds.add(credited.eventId());
        accountingItemCreditedEventHandler.handle(credited);

        assertThat(itemStatus(overdue)).isEqualTo(GoalItemDeliveryStatus.ITEM_CREDITED);
    }

    @Test
    @DisplayName("ITEM_CREDIT_FAILED with a goal_ref fails the student's contribution, once")
    void creditFailedFailsTheStudentsContribution() {
        UUID goalRef = UUID.randomUUID();
        Long goalId = goal(goalRef);
        Long failed = requested(goalId, "usr-student-failed", LocalDateTime.now());
        Long other = requested(goalId, "usr-student-other", LocalDateTime.now());
        double before = failures(GoalItemDeliveryMetrics.CAUSE_CREDIT_FAILED);
        EventEnvelope<ItemCreditFailedPayloadDto> creditFailed = EventEnvelope.of(
                AccountingItemCreditFailedEventHandler.EVENT_TYPE_ITEM_CREDIT_FAILED, "tema-08-accounting-service",
                new ItemCreditFailedPayloadDto("usr-student-failed", COURSE_ID, goalRef.toString(),
                        "INVENTORY_CAPACITY_EXCEEDED", "Capacity exceeded")).withOrganization(TestOrganizations.ORG_A);
        eventIds.add(creditFailed.eventId());

        accountingItemCreditFailedEventHandler.handle(creditFailed);
        accountingItemCreditFailedEventHandler.handle(creditFailed);

        assertThat(itemStatus(failed)).isEqualTo(GoalItemDeliveryStatus.ITEM_FAILED);
        assertThat(itemStatus(other)).isEqualTo(GoalItemDeliveryStatus.ITEM_REQUESTED);
        assertThat(failures(GoalItemDeliveryMetrics.CAUSE_CREDIT_FAILED)).isEqualTo(before + 1);
    }

    private Long goal(UUID goalRef) {
        Long id = goalRepository.save(GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .professorId("PROF_T9538")
                .goalRef(goalRef)
                .title("Meta colectiva con entrega fallida")
                .benefitType(GoalBenefitType.ITEM)
                .targetAmount(new BigDecimal("1000.00"))
                .committedAmount(new BigDecimal("1000.00"))
                .confirmedAmount(new BigDecimal("1000.00"))
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(LocalDateTime.now().plusDays(7))
                .status(GoalStatus.FUNDED)
                .deleted(false)
                .build()).getId();
        goalIds.add(id);
        return id;
    }

    private Long requested(Long goalId, String studentId, LocalDateTime requestedAt) {
        Long id = goalContributionRepository.save(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goalId)
                .studentId(studentId)
                .holdId("hld-goal-t9538-" + UUID.randomUUID())
                .confirmedAmount(new BigDecimal("500.00"))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.CHARGED)
                .itemStatus(GoalItemDeliveryStatus.ITEM_REQUESTED)
                .itemRequestedAt(requestedAt)
                .build()).getId();
        contributionIds.add(id);
        return id;
    }

    private GoalItemDeliveryStatus itemStatus(Long contributionId) {
        return goalContributionRepository.findById(contributionId).orElseThrow().getItemStatus();
    }

    private double failures(String cause) {
        return meterRegistry.get(GoalItemDeliveryMetrics.ITEM_DELIVERY_FAILED_METRIC)
                .tag(GoalItemDeliveryMetrics.CAUSE_TAG, cause).counter().count();
    }
}
