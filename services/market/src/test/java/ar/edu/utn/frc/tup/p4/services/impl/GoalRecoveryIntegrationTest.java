package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.configs.GoalProperties;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankCollectivePurchaseConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalSettlementType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.GoalFailureNotificationTrigger;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Integration test for {@link GoalRecoveryServiceImpl} (US-9475 T05, Task #9545):
 * verifies crash simulation between state changes and responses, and ensures
 * recovery completes without duplicate commands or double delivery.
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("GoalRecoveryService integration tests")
@SuppressWarnings("PMD.ExcessiveImports")
class GoalRecoveryIntegrationTest {

    private static final String COURSE_ID = "COURSE_G11_RECOVERY";
    private static final String PROFESSOR_ID = "PROF_G11";
    private static final Instant FIXED_NOW = Instant.parse("2026-10-17T16:00:00Z");
    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final LocalDateTime LOCAL_NOW = LocalDateTime.ofInstant(FIXED_NOW, UTC);

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private GoalContributionRepository contributionRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private BankHoldClient bankHoldClient;
    private OrderEventPublisher orderEventPublisher;
    private GoalFailureNotificationTrigger notificationTrigger;
    private GoalRecoveryServiceImpl recoveryService;

    @BeforeEach
    void setUp() {
        bankHoldClient = mock(BankHoldClient.class);
        orderEventPublisher = mock(OrderEventPublisher.class);
        notificationTrigger = mock(GoalFailureNotificationTrigger.class);

        MessagingProperties messagingProperties = new MessagingProperties();
        GoalProperties goalProperties = new GoalProperties();
        goalProperties.setSettlementRetryAfter(Duration.ofMinutes(5));
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        Clock clock = Clock.fixed(FIXED_NOW, UTC);

        recoveryService = new GoalRecoveryServiceImpl(
                goalRepository,
                contributionRepository,
                outboxEventRepository,
                bankHoldClient,
                notificationTrigger,
                goalProperties,
                new GoalItemDeliveryDispatcher(orderEventPublisher, messagingProperties, objectMapper,
                        new ItemConfirmedIconPolicy(false)),
                clock,
                new TransactionTemplate(transactionManager)
        );
    }

    @AfterEach
    void tearDown() {
        contributionRepository.deleteAll();
        outboxEventRepository.deleteAll();
        goalRepository.deleteAll();
    }

    @Test
    @DisplayName("crash in SETTLING: outbox command was processed but no reply; resends with same correlationId")
    void recoverSettling_simulatedCrashBeforeReply_resendsWithoutDuplicates() {
        GoalEntity goal = buildGoal("Settling Goal", GoalStatus.SETTLING, GoalBenefitType.ITEM);
        goal = goalRepository.saveAndFlush(goal);

        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goal.getId())
                .studentId("student-1")
                .holdId("hld-settling-1")
                .confirmedAmount(new BigDecimal("500.00"))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
        contribution = contributionRepository.saveAndFlush(contribution);

        UUID originalEventId = UUID.randomUUID();
        OutboxEventEntity outboxEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(originalEventId)
                .aggregateType(OutboxEventEntity.AGGREGATE_GOAL)
                .aggregateId(goal.getId())
                .messageKey(goal.getCourseId() + ":" + goal.bankOrderId())
                .topic("accounting.events")
                .eventType(OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM)
                .payload("{}")
                .createdAt(FIXED_NOW.minus(Duration.ofMinutes(10)))
                .processed(true)
                .build();
        outboxEventRepository.saveAndFlush(outboxEvent);

        recoveryService.recoverGoals();

        ArgumentCaptor<BankCollectivePurchaseConfirmRequestDto> captor =
                ArgumentCaptor.forClass(BankCollectivePurchaseConfirmRequestDto.class);
        verify(bankHoldClient, times(1)).confirmCollectivePurchase(any(SagaRouting.class), captor.capture(), eq(originalEventId));

        BankCollectivePurchaseConfirmRequestDto sent = captor.getValue();
        assertThat(sent.orderId()).isEqualTo(goal.bankOrderId());
        assertThat(sent.expectedHoldIds()).containsExactly("hld-settling-1");
        assertThat(sent.expectedTotalAmount()).isEqualByComparingTo("500.00");
        assertThat(sent.settlement()).isEqualTo(GoalSettlementType.GOAL_REACHED);

        assertThat(goalRepository.count()).isEqualTo(1);
        assertThat(contributionRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("SETTLING recent outbox command within settlement-retry-after is not resent")
    void recoverSettling_recentOutboxCommand_doesNotResend() {
        GoalEntity goal = buildGoal("Recent Settling Goal", GoalStatus.SETTLING, GoalBenefitType.ITEM);
        goal = goalRepository.saveAndFlush(goal);

        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goal.getId())
                .studentId("student-2")
                .holdId("hld-recent-2")
                .confirmedAmount(new BigDecimal("500.00"))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
        contributionRepository.saveAndFlush(contribution);

        OutboxEventEntity outboxEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(UUID.randomUUID())
                .aggregateType(OutboxEventEntity.AGGREGATE_GOAL)
                .aggregateId(goal.getId())
                .messageKey(goal.getCourseId() + ":" + goal.bankOrderId())
                .topic("accounting.events")
                .eventType(OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM)
                .payload("{}")
                .createdAt(FIXED_NOW.minus(Duration.ofMinutes(2)))
                .processed(true)
                .build();
        outboxEventRepository.saveAndFlush(outboxEvent);

        recoveryService.recoverGoals();

        verify(bankHoldClient, never()).confirmCollectivePurchase(any(), any(), any());
    }

    @Test
    @DisplayName("FAILED goal with held contribution: resends HOLD_RELEASE_REQUESTED")
    void recoverFailed_withHeldContribution_resendsRelease() {
        GoalEntity goal = buildGoal("Failed Goal", GoalStatus.FAILED, GoalBenefitType.EXTERNAL);
        goal = goalRepository.saveAndFlush(goal);

        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goal.getId())
                .studentId("student-3")
                .holdId("hld-failed-3")
                .confirmedAmount(new BigDecimal("100.00"))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.NOT_APPLICABLE)
                .build();
        contributionRepository.saveAndFlush(contribution);

        recoveryService.recoverGoals();

        ArgumentCaptor<BankHoldReleaseRequestDto> captor =
                ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        verify(bankHoldClient, times(1)).releaseHold(any(SagaRouting.class), captor.capture());

        BankHoldReleaseRequestDto sent = captor.getValue();
        assertThat(sent.holdId()).isEqualTo("hld-failed-3");
        assertThat(sent.releaseReason()).isEqualTo(BankHoldReleaseReason.COLLECTIVE_GOAL_NOT_REACHED);
    }

    @Test
    @DisplayName("FAILED goal whose release was just issued: does not resend HOLD_RELEASE_REQUESTED")
    void recoverFailed_withRecentRelease_doesNotResend() {
        GoalContributionEntity contribution = saveHeldContributionOfFailedGoal("hld-failed-4");
        saveReleaseRow(contribution.getId(), FIXED_NOW.minus(Duration.ofSeconds(30)), true);

        recoveryService.recoverGoals();

        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("FAILED goal whose release is still in the outbox: does not resend HOLD_RELEASE_REQUESTED")
    void recoverFailed_withUnrelayedRelease_doesNotResend() {
        GoalContributionEntity contribution = saveHeldContributionOfFailedGoal("hld-failed-5");
        saveReleaseRow(contribution.getId(), FIXED_NOW.minus(Duration.ofMinutes(10)), false);

        recoveryService.recoverGoals();

        verify(bankHoldClient, never()).releaseHold(any(), any());
    }

    @Test
    @DisplayName("FAILED goal whose release went unanswered past the retry window: resends HOLD_RELEASE_REQUESTED")
    void recoverFailed_withTimedOutRelease_resends() {
        GoalContributionEntity contribution = saveHeldContributionOfFailedGoal("hld-failed-6");
        saveReleaseRow(contribution.getId(), FIXED_NOW.minus(Duration.ofMinutes(10)), true);

        recoveryService.recoverGoals();

        verify(bankHoldClient, times(1)).releaseHold(any(SagaRouting.class), any(BankHoldReleaseRequestDto.class));
    }

    @Test
    @DisplayName("an order release row with the contribution's id does not hold back the contribution's release")
    void recoverFailed_withOrderReleaseOfSameId_resends() {
        GoalContributionEntity contribution = saveHeldContributionOfFailedGoal("hld-failed-7");
        outboxEventRepository.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(UUID.randomUUID())
                .aggregateType(OutboxEventEntity.AGGREGATE_ORDER)
                .aggregateId(contribution.getId())
                .topic("accounting.events")
                .eventType(OutboxBankHoldClient.EVENT_TYPE_RELEASE)
                .payload("{}")
                .createdAt(FIXED_NOW.minus(Duration.ofSeconds(30)))
                .processed(false)
                .build());

        recoveryService.recoverGoals();

        verify(bankHoldClient, times(1)).releaseHold(any(SagaRouting.class), any(BankHoldReleaseRequestDto.class));
    }

    private GoalContributionEntity saveHeldContributionOfFailedGoal(String holdId) {
        GoalEntity goal = goalRepository.saveAndFlush(
                buildGoal("Failed Goal " + holdId, GoalStatus.FAILED, GoalBenefitType.EXTERNAL));
        return contributionRepository.saveAndFlush(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goal.getId())
                .studentId("student-" + holdId)
                .holdId(holdId)
                .confirmedAmount(new BigDecimal("100.00"))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.NOT_APPLICABLE)
                .build());
    }

    private void saveReleaseRow(Long contributionId, Instant createdAt, boolean processed) {
        outboxEventRepository.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(UUID.randomUUID())
                .aggregateType(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION)
                .aggregateId(contributionId)
                .messageKey("student:" + contributionId)
                .topic("accounting.events")
                .eventType(OutboxBankHoldClient.EVENT_TYPE_RELEASE)
                .payload("{}")
                .createdAt(createdAt)
                .processed(processed)
                .build());
    }

    @Test
    @DisplayName("CANCELLED goal with held contribution: resends HOLD_RELEASE_REQUESTED with COLLECTIVE_CANCELLED")
    void recoverCancelled_withHeldContribution_resendsReleaseWithCancelledReason() {
        GoalEntity goal = buildGoal("Cancelled Goal", GoalStatus.CANCELLED, GoalBenefitType.EXTERNAL);
        goal = goalRepository.saveAndFlush(goal);

        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goal.getId())
                .studentId("student-4")
                .holdId("hld-cancelled-4")
                .confirmedAmount(new BigDecimal("150.00"))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.NOT_APPLICABLE)
                .build();
        contributionRepository.saveAndFlush(contribution);

        recoveryService.recoverGoals();

        ArgumentCaptor<BankHoldReleaseRequestDto> captor =
                ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        verify(bankHoldClient, times(1)).releaseHold(any(SagaRouting.class), captor.capture());

        BankHoldReleaseRequestDto sent = captor.getValue();
        assertThat(sent.holdId()).isEqualTo("hld-cancelled-4");
        assertThat(sent.releaseReason()).isEqualTo(BankHoldReleaseReason.COLLECTIVE_CANCELLED);
    }

    @Test
    @DisplayName("FUNDED goal with pending reward item: publishes ITEM_CONFIRMED and prevents duplicate delivery")
    void recoverFunded_withPendingItem_publishesAndPreventsDuplicateDelivery() {
        GoalEntity goal = buildGoal("Funded Goal", GoalStatus.FUNDED, GoalBenefitType.ITEM);
        goal.setItemType(ItemType.SHIELD);
        goal.setItemName("Aegis of Valor");
        goal.setItemConfiguration("{\"charges\":5,\"applicable_challenges\":\"ALL\",\"usable_in_exams\":true}");
        goal = goalRepository.saveAndFlush(goal);

        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(goal.getId())
                .studentId("student-5")
                .holdId("hld-funded-5")
                .confirmedAmount(new BigDecimal("500.00"))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.CHARGED)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
        contribution = contributionRepository.saveAndFlush(contribution);

        recoveryService.recoverGoals();

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher, times(1)).publish(any(), any(SagaRouting.class), envelopeCaptor.capture());

        GoalContributionEntity updated = contributionRepository.findById(contribution.getId()).orElseThrow();
        assertThat(updated.getItemStatus()).isEqualTo(GoalItemDeliveryStatus.ITEM_REQUESTED);
        assertThat(updated.getItemRequestedAt()).isNotNull();

        reset(orderEventPublisher);
        recoveryService.recoverGoals();
        verifyNoInteractions(orderEventPublisher);
    }

    @Test
    @DisplayName("OPEN goal with pending closes_at extension: resends with same eventId when past retry window and timeout active")
    void recoverOpen_withPendingClosesAtExtension_resendsWithSameEventId() {
        GoalEntity goal = buildGoal("Open Goal With Extension", GoalStatus.OPEN, GoalBenefitType.EXTERNAL);
        goal = goalRepository.saveAndFlush(goal);

        LocalDateTime newClosesAt = LOCAL_NOW.plusDays(7);
        LocalDateTime requestedAt = LOCAL_NOW.minusMinutes(6);
        goal.requestClosesAtExtension(newClosesAt, requestedAt);
        goal = goalRepository.saveAndFlush(goal);

        UUID previousEventId = UUID.randomUUID();
        outboxEventRepository.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(previousEventId)
                .aggregateType(OutboxEventEntity.AGGREGATE_GOAL)
                .aggregateId(goal.getId())
                .messageKey("course:" + COURSE_ID)
                .topic("accounting.events")
                .eventType(OutboxBankHoldClient.EVENT_TYPE_EXTEND)
                .payload("{}")
                .createdAt(FIXED_NOW.minus(Duration.ofMinutes(6)))
                .processed(true)
                .build());

        recoveryService.recoverGoals();

        ArgumentCaptor<HoldExpiryExtendRequestDto> requestCaptor =
                ArgumentCaptor.forClass(HoldExpiryExtendRequestDto.class);
        ArgumentCaptor<UUID> eventIdCaptor = ArgumentCaptor.forClass(UUID.class);

        verify(bankHoldClient, times(1)).extendHoldsExpiry(any(SagaRouting.class), requestCaptor.capture(), eventIdCaptor.capture());

        assertThat(eventIdCaptor.getValue()).isEqualTo(previousEventId);
        assertThat(requestCaptor.getValue().orderId()).isEqualTo(goal.bankOrderId());
        assertThat(requestCaptor.getValue().courseId()).isEqualTo(COURSE_ID);
        assertThat(requestCaptor.getValue().newExpiresAt())
                .isEqualTo(newClosesAt.plus(Duration.ofHours(1)).toInstant(ZoneOffset.UTC));
    }

    private GoalEntity buildGoal(String title, GoalStatus status, GoalBenefitType benefitType) {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalRef(UUID.randomUUID())
                .courseId(COURSE_ID)
                .professorId(PROFESSOR_ID)
                .title(title)
                .description("Goal for recovery integration test")
                .benefitType(benefitType)
                .externalBenefitTitle(benefitType == GoalBenefitType.EXTERNAL ? "Extra credit" : null)
                .targetAmount(new BigDecimal("500.00"))
                .committedAmount(new BigDecimal("500.00"))
                .confirmedAmount(new BigDecimal("500.00"))
                .contributorsCount(1)
                .contributionMode(GoalContributionMode.FREE)
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(LOCAL_NOW.minusHours(1))
                .status(status)
                .deleted(false)
                .build();
    }
}
