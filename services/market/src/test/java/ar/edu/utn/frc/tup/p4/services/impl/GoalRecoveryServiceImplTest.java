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
import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for {@link GoalRecoveryServiceImpl} (US-9475 T05, Task #9545).
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.ExcessiveImports")
class GoalRecoveryServiceImplTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final UUID GOAL_REF = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final Instant NOW_INSTANT = Instant.parse("2026-10-17T12:00:00Z");

    @Mock
    private GoalRepository goalRepository;

    @Mock
    private GoalContributionRepository contributionRepository;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private BankHoldClient bankHoldClient;

    @Mock
    private OrderEventPublisher orderEventPublisher;

    @Mock
    private GoalFailureNotificationTrigger failureNotificationTrigger;

    @Mock
    private PlatformTransactionManager transactionManager;

    private MessagingProperties messagingProperties;
    private GoalProperties goalProperties;
    private ObjectMapper objectMapper;
    private Clock clock;
    private TransactionTemplate transactionTemplate;
    private GoalRecoveryServiceImpl service;

    @BeforeEach
    void setUp() {
        messagingProperties = new MessagingProperties();
        goalProperties = new GoalProperties();
        goalProperties.setSettlementRetryAfter(Duration.ofMinutes(5));
        objectMapper = new ObjectMapper().findAndRegisterModules();
        clock = Clock.fixed(NOW_INSTANT, ZoneId.of("UTC"));

        transactionTemplate = new TransactionTemplate(transactionManager);

        lenient().when(goalRepository.findByStatusIn(any())).thenReturn(Collections.emptyList());

        service = new GoalRecoveryServiceImpl(
                goalRepository,
                contributionRepository,
                outboxEventRepository,
                bankHoldClient,
                failureNotificationTrigger,
                goalProperties,
                new GoalItemDeliveryDispatcher(orderEventPublisher, messagingProperties, objectMapper,
                        new ItemConfirmedIconPolicy(false)),
                clock,
                transactionTemplate);
    }

    @Test
    @DisplayName("recoverGoals: skips SETTLING goal when outbox confirm is not processed yet")
    void recoverSettling_shouldSkip_whenOutboxNotProcessed() {
        GoalEntity goal = buildGoal(10L, GoalStatus.SETTLING, GoalBenefitType.ITEM);
        when(goalRepository.findByStatusIn(List.of(GoalStatus.SETTLING, GoalStatus.FORFEITING)))
                .thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(goal));

        OutboxEventEntity outboxEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(UUID.randomUUID())
                .processed(false)
                .createdAt(NOW_INSTANT.minus(Duration.ofMinutes(10)))
                .build();
        when(outboxEventRepository.findByAggregateIdAndEventType(10L,
                OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM))
                .thenReturn(List.of(outboxEvent));

        service.recoverGoals();

        verify(bankHoldClient, never()).confirmCollectivePurchase(any(), any(), any());
    }

    @Test
    @DisplayName("recoverGoals: skips SETTLING goal when outbox confirm was sent recently within retryAfter")
    void recoverSettling_shouldSkip_whenOutboxSentRecently() {
        GoalEntity goal = buildGoal(10L, GoalStatus.SETTLING, GoalBenefitType.ITEM);
        when(goalRepository.findByStatusIn(List.of(GoalStatus.SETTLING, GoalStatus.FORFEITING)))
                .thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(goal));

        OutboxEventEntity outboxEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(UUID.randomUUID())
                .processed(true)
                .createdAt(NOW_INSTANT.minus(Duration.ofMinutes(2)))
                .build();
        when(outboxEventRepository.findByAggregateIdAndEventType(10L,
                OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM))
                .thenReturn(List.of(outboxEvent));

        service.recoverGoals();

        verify(bankHoldClient, never()).confirmCollectivePurchase(any(), any(), any());
    }

    @Test
    @DisplayName("recoverGoals: resends collective confirm with same eventId when outbox timed out")
    void recoverSettling_shouldResendWithSameCorrelationId_whenOutboxTimedOut() {
        GoalEntity goal = buildGoal(10L, GoalStatus.SETTLING, GoalBenefitType.ITEM);
        when(goalRepository.findByStatusIn(List.of(GoalStatus.SETTLING, GoalStatus.FORFEITING)))
                .thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(goal));

        UUID originalEventId = UUID.randomUUID();
        OutboxEventEntity outboxEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(originalEventId)
                .processed(true)
                .createdAt(NOW_INSTANT.minus(Duration.ofMinutes(10)))
                .build();
        when(outboxEventRepository.findByAggregateIdAndEventType(10L,
                OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM))
                .thenReturn(List.of(outboxEvent));

        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(1L)
                .goalId(10L)
                .studentId("std-1")
                .holdId("hld-1")
                .confirmedAmount(new BigDecimal("100.00"))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
        when(contributionRepository.findByGoalIdAndStatusIn(10L, Set.of(GoalContributionStatus.HELD)))
                .thenReturn(List.of(contribution));

        service.recoverGoals();

        ArgumentCaptor<BankCollectivePurchaseConfirmRequestDto> captor =
                ArgumentCaptor.forClass(BankCollectivePurchaseConfirmRequestDto.class);
        verify(bankHoldClient).confirmCollectivePurchase(any(SagaRouting.class), captor.capture(), eq(originalEventId));

        BankCollectivePurchaseConfirmRequestDto request = captor.getValue();
        assertThat(request.orderId()).isEqualTo(GOAL_REF.toString());
        assertThat(request.expectedHoldIds()).containsExactly("hld-1");
        assertThat(request.expectedTotalAmount()).isEqualByComparingTo("100.00");
        assertThat(request.settlement()).isEqualTo(GoalSettlementType.GOAL_REACHED);
    }

    @Test
    @DisplayName("recoverGoals: cancel_pending goal with no held contributions is cancelled as archived (US-9476 D24)")
    void recoverCancelPending_shouldCancel_whenNoHeldContributions() {
        GoalEntity goal = buildGoal(11L, GoalStatus.SETTLING, GoalBenefitType.EXTERNAL);
        goal.markCancelPending();
        when(goalRepository.findByStatusIn(List.of(GoalStatus.SETTLING, GoalStatus.FORFEITING)))
                .thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(goal));
        when(outboxEventRepository.findByAggregateIdAndEventType(11L,
                OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM))
                .thenReturn(Collections.emptyList());
        when(contributionRepository.findByGoalIdAndStatusIn(11L, Set.of(GoalContributionStatus.HELD)))
                .thenReturn(Collections.emptyList());

        service.recoverGoals();

        assertThat(goal.getStatus()).isEqualTo(GoalStatus.CANCELLED);
        verify(goalRepository).saveAndFlush(goal);
        verify(failureNotificationTrigger).onGoalCancelledByCourseArchive(goal);
        verify(bankHoldClient, never()).confirmCollectivePurchase(any(), any(), any());
    }

    @Test
    @DisplayName("recoverGoals: cancel_pending goal with held contributions re-sends its lost collective charge")
    void recoverCancelPending_shouldResendTheCharge_whenHeldContributionsRemain() {
        GoalEntity goal = buildGoal(12L, GoalStatus.FORFEITING, GoalBenefitType.EXTERNAL);
        goal.markCancelPending();
        when(goalRepository.findByStatusIn(List.of(GoalStatus.SETTLING, GoalStatus.FORFEITING)))
                .thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(12L)).thenReturn(Optional.of(goal));
        when(outboxEventRepository.findByAggregateIdAndEventType(12L,
                OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM))
                .thenReturn(Collections.emptyList());
        when(contributionRepository.findByGoalIdAndStatusIn(12L, Set.of(GoalContributionStatus.HELD)))
                .thenReturn(List.of(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                        .id(120L).goalId(12L).studentId("std-1").holdId("hld-120")
                        .confirmedAmount(new BigDecimal("100.00"))
                        .status(GoalContributionStatus.HELD).build()));

        service.recoverGoals();

        assertThat(goal.getStatus()).isEqualTo(GoalStatus.FORFEITING);
        verify(bankHoldClient).confirmCollectivePurchase(any(SagaRouting.class), any(), any());
    }

    @Test
    @DisplayName("recoverGoals: forfeiting goal with no held contributions transitions to FAILED directly")
    void recoverForfeiting_shouldFailDirectly_whenNoHeldContributions() {
        GoalEntity goal = buildGoal(10L, GoalStatus.FORFEITING, GoalBenefitType.EXTERNAL);
        when(goalRepository.findByStatusIn(List.of(GoalStatus.SETTLING, GoalStatus.FORFEITING)))
                .thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(goal));
        when(outboxEventRepository.findByAggregateIdAndEventType(10L,
                OutboxBankHoldClient.EVENT_TYPE_COLLECTIVE_CONFIRM))
                .thenReturn(Collections.emptyList());
        when(contributionRepository.findByGoalIdAndStatusIn(10L, Set.of(GoalContributionStatus.HELD)))
                .thenReturn(Collections.emptyList());

        service.recoverGoals();

        assertThat(goal.getStatus()).isEqualTo(GoalStatus.FAILED);
        verify(goalRepository).saveAndFlush(goal);
        verify(failureNotificationTrigger).onGoalFailedWithForfeit(goal);
        verify(bankHoldClient, never()).confirmCollectivePurchase(any(), any(), any());
    }

    @Test
    @DisplayName("recoverGoals: resends HOLD_RELEASE_REQUESTED for FAILED goals with held contributions")
    void recoverFailed_shouldResendRelease_whenContributionsHeld() {
        GoalEntity goal = buildGoal(20L, GoalStatus.FAILED, GoalBenefitType.ITEM);
        when(goalRepository.findByStatusIn(List.of(GoalStatus.FAILED, GoalStatus.CANCELLED)))
                .thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(goal));

        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(2L)
                .goalId(20L)
                .studentId("std-2")
                .holdId("hld-2")
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
        when(contributionRepository.findByGoalIdAndStatusIn(20L, Set.of(GoalContributionStatus.HELD)))
                .thenReturn(List.of(contribution));

        service.recoverGoals();

        ArgumentCaptor<BankHoldReleaseRequestDto> captor =
                ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        verify(bankHoldClient).releaseHold(any(SagaRouting.class), captor.capture());

        BankHoldReleaseRequestDto request = captor.getValue();
        assertThat(request.holdId()).isEqualTo("hld-2");
        assertThat(request.releaseReason()).isEqualTo(BankHoldReleaseReason.COLLECTIVE_GOAL_NOT_REACHED);
    }

    @Test
    @DisplayName("recoverGoals: resends HOLD_RELEASE_REQUESTED with CANCELLED reason for CANCELLED goals")
    void recoverCancelled_shouldResendRelease_withCancelledReason() {
        GoalEntity goal = buildGoal(21L, GoalStatus.CANCELLED, GoalBenefitType.ITEM);
        when(goalRepository.findByStatusIn(List.of(GoalStatus.FAILED, GoalStatus.CANCELLED)))
                .thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(goal));

        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(3L)
                .goalId(21L)
                .studentId("std-3")
                .holdId("hld-3")
                .status(GoalContributionStatus.HELD)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
        when(contributionRepository.findByGoalIdAndStatusIn(21L, Set.of(GoalContributionStatus.HELD)))
                .thenReturn(List.of(contribution));

        service.recoverGoals();

        ArgumentCaptor<BankHoldReleaseRequestDto> captor =
                ArgumentCaptor.forClass(BankHoldReleaseRequestDto.class);
        verify(bankHoldClient).releaseHold(any(SagaRouting.class), captor.capture());

        BankHoldReleaseRequestDto request = captor.getValue();
        assertThat(request.holdId()).isEqualTo("hld-3");
        assertThat(request.releaseReason()).isEqualTo(BankHoldReleaseReason.COLLECTIVE_CANCELLED);
    }

    @Test
    @DisplayName("recoverGoals: publishes ITEM_CONFIRMED for FUNDED goals with CHARGED pending item contributions")
    void recoverFunded_shouldPublishItemConfirmed_whenItemPending() {
        GoalEntity goal = buildGoal(30L, GoalStatus.FUNDED, GoalBenefitType.ITEM);
        goal.setItemType(ItemType.SHIELD);
        goal.setItemName("Golden Shield");
        goal.setItemConfiguration("{\"charges\":3,\"applicable_challenges\":\"ALL\",\"usable_in_exams\":true}");

        when(goalRepository.findByStatusIn(List.of(GoalStatus.FUNDED)))
                .thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(30L)).thenReturn(Optional.of(goal));

        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(4L)
                .goalId(30L)
                .studentId("std-4")
                .holdId("hld-4")
                .confirmedAmount(new BigDecimal("50.00"))
                .pendingAmount(BigDecimal.ZERO)
                .status(GoalContributionStatus.CHARGED)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
        when(contributionRepository.findByGoalIdAndStatus(30L, GoalContributionStatus.CHARGED))
                .thenReturn(List.of(contribution));

        service.recoverGoals();

        ArgumentCaptor<EventEnvelope> envelopeCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        ArgumentCaptor<SagaRouting> routingCaptor = ArgumentCaptor.forClass(SagaRouting.class);
        verify(orderEventPublisher).publish(eq(messagingProperties.getTopics().getMarketEvents()),
                routingCaptor.capture(), envelopeCaptor.capture());

        EventEnvelope envelope = envelopeCaptor.getValue();
        assertThat(envelope.eventType()).isEqualTo("ITEM_CONFIRMED");
        ItemConfirmedPayloadDto payload = (ItemConfirmedPayloadDto) envelope.payload();
        assertThat(payload.studentId()).isEqualTo("std-4");
        assertThat(payload.courseId()).isEqualTo(COURSE_ID);
        assertThat(payload.orderId()).isEqualTo(GOAL_REF.toString());
        assertThat(payload.catalogItemId()).isEqualTo(GOAL_REF.toString());
        assertThat(payload.itemName()).isEqualTo("Golden Shield");
        assertThat(payload.itemType()).isEqualTo(ItemType.SHIELD);
        assertThat(payload.maxCharges()).isEqualTo(3);
        assertThat(routingCaptor.getValue().aggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION);
        assertThat(routingCaptor.getValue().aggregateId()).isEqualTo(4L);
        assertThat(routingCaptor.getValue().messageKey()).isEqualTo("std-4");

        assertThat(contribution.getItemStatus()).isEqualTo(GoalItemDeliveryStatus.ITEM_REQUESTED);
        assertThat(contribution.getItemRequestedAt()).isNotNull();
        verify(contributionRepository).saveAll(List.of(contribution));
    }

    @Test
    @DisplayName("recoverGoals: skips FUNDED goals with EXTERNAL benefit type")
    void recoverFunded_shouldSkip_whenExternalBenefit() {
        GoalEntity goal = buildGoal(31L, GoalStatus.FUNDED, GoalBenefitType.EXTERNAL);
        when(goalRepository.findByStatusIn(List.of(GoalStatus.FUNDED)))
                .thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(31L)).thenReturn(Optional.of(goal));

        service.recoverGoals();

        verifyNoInteractions(orderEventPublisher);
    }

    @Test
    @DisplayName("onApplicationReady: triggers recoverGoals")
    void onApplicationReady_shouldTriggerRecovery() {
        when(goalRepository.findByStatusIn(any())).thenReturn(Collections.emptyList());

        service.onApplicationReady();

        verify(goalRepository).findByStatusIn(List.of(GoalStatus.SETTLING, GoalStatus.FORFEITING));
    }

    @Test
    @DisplayName("recoverGoals: resends pending closes_at extension with exact same eventId when past retry window and timeout active")
    void recoverPendingClosesAt_shouldResendWithSameEventId_whenPastRetryWindowAndTimeoutActive() {
        GoalEntity goal = buildGoal(50L, GoalStatus.OPEN, GoalBenefitType.EXTERNAL);
        LocalDateTime newClosesAt = LocalDateTime.of(2026, 11, 1, 12, 0);
        LocalDateTime requestedAt = LocalDateTime.ofInstant(NOW_INSTANT.minus(Duration.ofMinutes(5)), ZoneOffset.UTC);
        goal.requestClosesAtExtension(newClosesAt, requestedAt);

        when(goalRepository.findByStatusIn(List.of(GoalStatus.OPEN)))
                .thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(50L)).thenReturn(Optional.of(goal));

        UUID previousEventId = UUID.randomUUID();
        OutboxEventEntity outboxEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(previousEventId)
                .aggregateType(OutboxEventEntity.AGGREGATE_GOAL)
                .aggregateId(50L)
                .eventType(OutboxBankHoldClient.EVENT_TYPE_EXTEND)
                .processed(true)
                .createdAt(NOW_INSTANT.minus(Duration.ofMinutes(8)))
                .processedAt(NOW_INSTANT.minus(Duration.ofMinutes(6)))
                .build();

        when(outboxEventRepository.findByAggregateTypeAndAggregateIdAndEventType(
                OutboxEventEntity.AGGREGATE_GOAL, 50L, OutboxBankHoldClient.EVENT_TYPE_EXTEND))
                .thenReturn(List.of(outboxEvent));

        service.recoverGoals();

        ArgumentCaptor<HoldExpiryExtendRequestDto> requestCaptor =
                ArgumentCaptor.forClass(HoldExpiryExtendRequestDto.class);
        ArgumentCaptor<UUID> eventIdCaptor = ArgumentCaptor.forClass(UUID.class);

        verify(bankHoldClient).extendHoldsExpiry(any(), requestCaptor.capture(), eventIdCaptor.capture());

        assertThat(eventIdCaptor.getValue()).isEqualTo(previousEventId);
        Instant expectedExpiresAt = newClosesAt.plus(goalProperties.getHoldTtlMargin()).toInstant(ZoneOffset.UTC);
        assertThat(requestCaptor.getValue().newExpiresAt()).isEqualTo(expectedExpiresAt);
        assertThat(requestCaptor.getValue().orderId()).isEqualTo(GOAL_REF.toString());
        assertThat(requestCaptor.getValue().courseId()).isEqualTo(COURSE_ID);
    }

    @Test
    @DisplayName("recoverGoals: does not resend when relay was delayed and processed recently despite old createdAt")
    void recoverPendingClosesAt_shouldNotResend_whenRelayWasDelayedAndProcessedRecently() {
        GoalEntity goal = buildGoal(55L, GoalStatus.OPEN, GoalBenefitType.EXTERNAL);
        goal.requestClosesAtExtension(LocalDateTime.of(2026, 11, 1, 12, 0),
                LocalDateTime.ofInstant(NOW_INSTANT.minus(Duration.ofMinutes(8)), ZoneOffset.UTC));

        when(goalRepository.findByStatusIn(List.of(GoalStatus.OPEN)))
                .thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(55L)).thenReturn(Optional.of(goal));

        OutboxEventEntity outboxEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(UUID.randomUUID())
                .aggregateType(OutboxEventEntity.AGGREGATE_GOAL)
                .aggregateId(55L)
                .eventType(OutboxBankHoldClient.EVENT_TYPE_EXTEND)
                .processed(true)
                .createdAt(NOW_INSTANT.minus(Duration.ofMinutes(8)))
                .processedAt(NOW_INSTANT.minus(Duration.ofMinutes(1)))
                .build();

        when(outboxEventRepository.findByAggregateTypeAndAggregateIdAndEventType(
                OutboxEventEntity.AGGREGATE_GOAL, 55L, OutboxBankHoldClient.EVENT_TYPE_EXTEND))
                .thenReturn(List.of(outboxEvent));

        service.recoverGoals();

        verify(bankHoldClient, never()).extendHoldsExpiry(any(), any(), any());
    }

    @Test
    @DisplayName("recoverGoals: does not resend pending extension when within retry window")
    void recoverPendingClosesAt_shouldNotResend_whenWithinRetryWindow() {
        GoalEntity goal = buildGoal(51L, GoalStatus.OPEN, GoalBenefitType.EXTERNAL);
        goal.requestClosesAtExtension(LocalDateTime.of(2026, 11, 1, 12, 0),
                LocalDateTime.ofInstant(NOW_INSTANT.minus(Duration.ofMinutes(2)), ZoneOffset.UTC));

        when(goalRepository.findByStatusIn(List.of(GoalStatus.OPEN)))
                .thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(51L)).thenReturn(Optional.of(goal));

        OutboxEventEntity outboxEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(UUID.randomUUID())
                .aggregateType(OutboxEventEntity.AGGREGATE_GOAL)
                .aggregateId(51L)
                .eventType(OutboxBankHoldClient.EVENT_TYPE_EXTEND)
                .processed(true)
                .createdAt(NOW_INSTANT.minus(Duration.ofMinutes(2)))
                .processedAt(NOW_INSTANT.minus(Duration.ofMinutes(2)))
                .build();

        when(outboxEventRepository.findByAggregateTypeAndAggregateIdAndEventType(
                OutboxEventEntity.AGGREGATE_GOAL, 51L, OutboxBankHoldClient.EVENT_TYPE_EXTEND))
                .thenReturn(List.of(outboxEvent));

        service.recoverGoals();

        verify(bankHoldClient, never()).extendHoldsExpiry(any(), any(), any());
    }

    @Test
    @DisplayName("recoverGoals: does not resend pending extension when outbox row is not yet processed")
    void recoverPendingClosesAt_shouldNotResend_whenOutboxRowNotProcessed() {
        GoalEntity goal = buildGoal(52L, GoalStatus.OPEN, GoalBenefitType.EXTERNAL);
        goal.requestClosesAtExtension(LocalDateTime.of(2026, 11, 1, 12, 0),
                LocalDateTime.ofInstant(NOW_INSTANT.minus(Duration.ofMinutes(5)), ZoneOffset.UTC));

        when(goalRepository.findByStatusIn(List.of(GoalStatus.OPEN)))
                .thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(52L)).thenReturn(Optional.of(goal));

        OutboxEventEntity outboxEvent = OutboxEventEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(UUID.randomUUID())
                .aggregateType(OutboxEventEntity.AGGREGATE_GOAL)
                .aggregateId(52L)
                .eventType(OutboxBankHoldClient.EVENT_TYPE_EXTEND)
                .processed(false)
                .createdAt(NOW_INSTANT.minus(Duration.ofMinutes(6)))
                .build();

        when(outboxEventRepository.findByAggregateTypeAndAggregateIdAndEventType(
                OutboxEventEntity.AGGREGATE_GOAL, 52L, OutboxBankHoldClient.EVENT_TYPE_EXTEND))
                .thenReturn(List.of(outboxEvent));

        service.recoverGoals();

        verify(bankHoldClient, never()).extendHoldsExpiry(any(), any(), any());
    }

    @Test
    @DisplayName("recoverGoals: does not resend when goal has no pending extension")
    void recoverPendingClosesAt_shouldNotResend_whenNoPendingExtension() {
        GoalEntity goal = buildGoal(53L, GoalStatus.OPEN, GoalBenefitType.EXTERNAL);

        when(goalRepository.findByStatusIn(List.of(GoalStatus.OPEN)))
                .thenReturn(List.of(goal));

        service.recoverGoals();

        verify(outboxEventRepository, never()).findByAggregateTypeAndAggregateIdAndEventType(
                eq(OutboxEventEntity.AGGREGATE_GOAL), eq(53L), eq(OutboxBankHoldClient.EVENT_TYPE_EXTEND));
        verify(bankHoldClient, never()).extendHoldsExpiry(any(), any(), any());
    }

    @Test
    @DisplayName("recoverGoals: does not resend pending extension when extension timeout has expired")
    void recoverPendingClosesAt_shouldNotResend_whenExtensionTimeoutExpired() {
        GoalEntity goal = buildGoal(54L, GoalStatus.OPEN, GoalBenefitType.EXTERNAL);
        goal.requestClosesAtExtension(LocalDateTime.of(2026, 11, 1, 12, 0),
                LocalDateTime.ofInstant(NOW_INSTANT.minus(Duration.ofMinutes(25)), ZoneOffset.UTC));

        when(goalRepository.findByStatusIn(List.of(GoalStatus.OPEN)))
                .thenReturn(List.of(goal));
        when(goalRepository.findByIdForUpdate(54L)).thenReturn(Optional.of(goal));

        service.recoverGoals();

        verify(outboxEventRepository, never()).findByAggregateTypeAndAggregateIdAndEventType(
                eq(OutboxEventEntity.AGGREGATE_GOAL), eq(54L), eq(OutboxBankHoldClient.EVENT_TYPE_EXTEND));
        verify(bankHoldClient, never()).extendHoldsExpiry(any(), any(), any());
    }

    private static GoalEntity buildGoal(Long id, GoalStatus status, GoalBenefitType benefitType) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .goalRef(GOAL_REF)
                .courseId(COURSE_ID)
                .professorId("prof-1")
                .title("Test Goal")
                .targetAmount(new BigDecimal("500.00"))
                .committedAmount(new BigDecimal("500.00"))
                .confirmedAmount(new BigDecimal("500.00"))
                .status(status)
                .benefitType(benefitType)
                .closesAt(LocalDateTime.of(2026, 10, 15, 12, 0))
                .build();
        return goal;
    }
}
