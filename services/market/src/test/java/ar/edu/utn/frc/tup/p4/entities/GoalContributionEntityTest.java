package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.exceptions.IllegalGoalContributionStateTransitionException;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("GoalContributionEntity unit tests")
class GoalContributionEntityTest {

    @Test
    @DisplayName("initialItemStatusFor maps ITEM to PENDING, EXTERNAL to NOT_APPLICABLE, and rejects null")
    void initialItemStatusForMapsBenefitType() {
        assertEquals(GoalItemDeliveryStatus.PENDING,
                GoalContributionEntity.initialItemStatusFor(GoalBenefitType.ITEM));
        assertEquals(GoalItemDeliveryStatus.NOT_APPLICABLE,
                GoalContributionEntity.initialItemStatusFor(GoalBenefitType.EXTERNAL));
        assertThrows(IllegalArgumentException.class,
                () -> GoalContributionEntity.initialItemStatusFor(null));
    }

    @Test
    @DisplayName("requestHold initiates hold on a new contribution row")
    void requestHoldOnNewRow() {
        GoalContributionEntity contribution = new GoalContributionEntity();
        BigDecimal amount = new BigDecimal("150.00");

        contribution.requestHold(amount);

        assertEquals(GoalContributionStatus.HOLD_REQUESTED, contribution.getStatus());
        assertEquals(new BigDecimal("0.00"), contribution.getConfirmedAmount());
        assertEquals(new BigDecimal("150.00"), contribution.getPendingAmount());
        assertNotNull(contribution.getUpdatedAt());
    }

    @Test
    @DisplayName("requestHold retries hold on existing REJECTED row")
    void requestHoldRetriesFromRejected() {
        LocalDateTime initialUpdatedAt = LocalDateTime.of(2026, 2, 1, 9, 0);
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(77L)
                .goalId(10L)
                .studentId("student-42")
                .status(GoalContributionStatus.REJECTED)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .confirmedAmount(new BigDecimal("0.00"))
                .pendingAmount(new BigDecimal("0.00"))
                .updatedAt(initialUpdatedAt)
                .build();

        contribution.requestHold(new BigDecimal("175.50"));

        assertEquals(77L, contribution.getId());
        assertEquals(10L, contribution.getGoalId());
        assertEquals("student-42", contribution.getStudentId());
        assertEquals(GoalContributionStatus.HOLD_REQUESTED, contribution.getStatus());
        assertEquals(new BigDecimal("0.00"), contribution.getConfirmedAmount());
        assertEquals(new BigDecimal("175.50"), contribution.getPendingAmount());
        assertTrue(contribution.getUpdatedAt().isAfter(initialUpdatedAt));
    }

    @Test
    @DisplayName("requestHold rejects null, negative, and zero amounts")
    void requestHoldRejectsInvalidAmounts() {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalContributionStatus.REJECTED)
                .confirmedAmount(new BigDecimal("0.00"))
                .pendingAmount(new BigDecimal("0.00"))
                .build();

        assertThrows(IllegalArgumentException.class,
                () -> contribution.requestHold(null));
        assertThrows(IllegalArgumentException.class,
                () -> contribution.requestHold(new BigDecimal("-10.00")));
        assertThrows(IllegalArgumentException.class,
                () -> contribution.requestHold(BigDecimal.ZERO));
        assertEquals(GoalContributionStatus.REJECTED, contribution.getStatus());
    }

    @ParameterizedTest
    @EnumSource(value = GoalContributionStatus.class, names = "REJECTED", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("requestHold from non-null non-REJECTED states throws and preserves state")
    void requestHoldFromIllegalStatesThrows(GoalContributionStatus status) {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(status)
                .confirmedAmount(new BigDecimal("50.00"))
                .pendingAmount(new BigDecimal("25.00"))
                .build();

        assertThrows(IllegalGoalContributionStateTransitionException.class,
                () -> contribution.requestHold(new BigDecimal("100.00")));
        assertEquals(status, contribution.getStatus());
        assertEquals(new BigDecimal("50.00"), contribution.getConfirmedAmount());
        assertEquals(new BigDecimal("25.00"), contribution.getPendingAmount());
    }

    @Test
    @DisplayName("requestIncrease transitions HELD to INCREASE_REQUESTED and sets pendingAmount")
    void requestIncreaseFromHeld() {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalContributionStatus.HELD)
                .holdId("hold-001")
                .confirmedAmount(new BigDecimal("100.00"))
                .pendingAmount(new BigDecimal("0.00"))
                .build();

        contribution.requestIncrease(new BigDecimal("50.00"));

        assertEquals(GoalContributionStatus.INCREASE_REQUESTED, contribution.getStatus());
        assertEquals(new BigDecimal("100.00"), contribution.getConfirmedAmount());
        assertEquals(new BigDecimal("50.00"), contribution.getPendingAmount());
    }

    @Test
    @DisplayName("requestIncrease rejects null, negative, and zero amounts")
    void requestIncreaseRejectsInvalidAmounts() {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalContributionStatus.HELD)
                .confirmedAmount(new BigDecimal("100.00"))
                .pendingAmount(new BigDecimal("0.00"))
                .build();

        assertThrows(IllegalArgumentException.class,
                () -> contribution.requestIncrease(null));
        assertThrows(IllegalArgumentException.class,
                () -> contribution.requestIncrease(new BigDecimal("-5.00")));
        assertThrows(IllegalArgumentException.class,
                () -> contribution.requestIncrease(BigDecimal.ZERO));
        assertEquals(GoalContributionStatus.HELD, contribution.getStatus());
    }

    @ParameterizedTest
    @EnumSource(value = GoalContributionStatus.class, names = "HELD", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("requestIncrease from non-HELD states throws and preserves state")
    void requestIncreaseFromIllegalStatesThrows(GoalContributionStatus status) {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(status)
                .confirmedAmount(new BigDecimal("50.00"))
                .pendingAmount(new BigDecimal("25.00"))
                .build();

        assertThrows(IllegalGoalContributionStateTransitionException.class,
                () -> contribution.requestIncrease(new BigDecimal("30.00")));
        assertEquals(status, contribution.getStatus());
    }

    @Test
    @DisplayName("applyHeld transitions HOLD_REQUESTED to HELD and resets pending")
    void applyHeldFromHoldRequested() {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalContributionStatus.HOLD_REQUESTED)
                .confirmedAmount(new BigDecimal("0.00"))
                .pendingAmount(new BigDecimal("75.00"))
                .build();

        contribution.applyHeld("hold-123", new BigDecimal("75.00"));

        assertEquals(GoalContributionStatus.HELD, contribution.getStatus());
        assertEquals("hold-123", contribution.getHoldId());
        assertEquals(new BigDecimal("75.00"), contribution.getConfirmedAmount());
        assertEquals(new BigDecimal("0.00"), contribution.getPendingAmount());
    }

    @Test
    @DisplayName("applyHeld transitions INCREASE_REQUESTED to HELD, matching existing holdId")
    void applyHeldFromIncreaseRequested() {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalContributionStatus.INCREASE_REQUESTED)
                .holdId("hold-123")
                .confirmedAmount(new BigDecimal("75.00"))
                .pendingAmount(new BigDecimal("25.00"))
                .build();

        contribution.applyHeld("hold-123", new BigDecimal("100.00"));

        assertEquals(GoalContributionStatus.HELD, contribution.getStatus());
        assertEquals("hold-123", contribution.getHoldId());
        assertEquals(new BigDecimal("100.00"), contribution.getConfirmedAmount());
        assertEquals(new BigDecimal("0.00"), contribution.getPendingAmount());
    }

    @Test
    @DisplayName("applyHeld rejects invalid holdId, total mismatch, and mismatched holdId on increase")
    void applyHeldValidationErrors() {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalContributionStatus.INCREASE_REQUESTED)
                .holdId("hold-original")
                .confirmedAmount(new BigDecimal("50.00"))
                .pendingAmount(new BigDecimal("30.00"))
                .build();

        assertThrows(IllegalArgumentException.class,
                () -> contribution.applyHeld(null, new BigDecimal("80.00")));
        assertThrows(IllegalArgumentException.class,
                () -> contribution.applyHeld("   ", new BigDecimal("80.00")));
        assertThrows(IllegalArgumentException.class,
                () -> contribution.applyHeld("hold-original", null));
        assertThrows(IllegalArgumentException.class,
                () -> contribution.applyHeld("hold-original", BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> contribution.applyHeld("hold-mismatch", new BigDecimal("80.00")));
        assertThrows(IllegalArgumentException.class,
                () -> contribution.applyHeld("hold-original", new BigDecimal("85.00")));

        assertEquals(GoalContributionStatus.INCREASE_REQUESTED, contribution.getStatus());
        assertEquals(new BigDecimal("50.00"), contribution.getConfirmedAmount());
        assertEquals(new BigDecimal("30.00"), contribution.getPendingAmount());
    }

    @ParameterizedTest
    @EnumSource(value = GoalContributionStatus.class,
            names = {"HOLD_REQUESTED", "INCREASE_REQUESTED"},
            mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("applyHeld from states other than HOLD_REQUESTED or INCREASE_REQUESTED throws")
    void applyHeldFromIllegalStatesThrows(GoalContributionStatus status) {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(status)
                .confirmedAmount(new BigDecimal("50.00"))
                .pendingAmount(new BigDecimal("30.00"))
                .build();

        assertThrows(IllegalGoalContributionStateTransitionException.class,
                () -> contribution.applyHeld("hold-1", new BigDecimal("80.00")));
        assertEquals(status, contribution.getStatus());
    }

    @Test
    @DisplayName("applyRejected from HOLD_REQUESTED transitions to REJECTED and resets pending")
    void applyRejectedFromHoldRequested() {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalContributionStatus.HOLD_REQUESTED)
                .confirmedAmount(new BigDecimal("0.00"))
                .pendingAmount(new BigDecimal("50.00"))
                .build();

        contribution.applyRejected();

        assertEquals(GoalContributionStatus.REJECTED, contribution.getStatus());
        assertEquals(new BigDecimal("0.00"), contribution.getConfirmedAmount());
        assertEquals(new BigDecimal("0.00"), contribution.getPendingAmount());
    }

    @Test
    @DisplayName("applyRejected from INCREASE_REQUESTED transitions to HELD keeping confirmed total")
    void applyRejectedFromIncreaseRequested() {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalContributionStatus.INCREASE_REQUESTED)
                .holdId("hold-xyz")
                .confirmedAmount(new BigDecimal("60.00"))
                .pendingAmount(new BigDecimal("20.00"))
                .build();

        contribution.applyRejected();

        assertEquals(GoalContributionStatus.HELD, contribution.getStatus());
        assertEquals("hold-xyz", contribution.getHoldId());
        assertEquals(new BigDecimal("60.00"), contribution.getConfirmedAmount());
        assertEquals(new BigDecimal("0.00"), contribution.getPendingAmount());
    }

    @Test
    @DisplayName("a rejected increase records amount, reason and time, and keeps the confirmed total")
    void rejectedIncreaseRecordsTheOutcome() {
        GoalContributionEntity contribution = heldWithIncreaseRequested();
        LocalDateTime before = LocalDateTime.now().minusSeconds(1);

        contribution.applyRejected("INSUFFICIENT_BALANCE");

        assertEquals(GoalContributionStatus.HELD, contribution.getStatus());
        assertEquals(new BigDecimal("60.00"), contribution.getConfirmedAmount());
        assertEquals(new BigDecimal("20.00"), contribution.getLastRejectedIncreaseAmount());
        assertEquals("INSUFFICIENT_BALANCE", contribution.getLastRejectedIncreaseReason());
        assertTrue(contribution.getLastRejectedIncreaseAt().isAfter(before));
    }

    @Test
    @DisplayName("a rejected increase truncates a reason longer than the column")
    void rejectedIncreaseTruncatesTheReason() {
        GoalContributionEntity contribution = heldWithIncreaseRequested();

        contribution.applyRejected("X".repeat(GoalContributionEntity.REJECTION_REASON_LENGTH + 50));

        assertEquals(GoalContributionEntity.REJECTION_REASON_LENGTH,
                contribution.getLastRejectedIncreaseReason().length());
    }

    @Test
    @DisplayName("a rejected first hold records no increase rejection")
    void rejectedFirstHoldRecordsNothing() {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalContributionStatus.HOLD_REQUESTED)
                .confirmedAmount(new BigDecimal("0.00"))
                .pendingAmount(new BigDecimal("50.00"))
                .build();

        contribution.applyRejected("INSUFFICIENT_BALANCE");

        assertEquals(GoalContributionStatus.REJECTED, contribution.getStatus());
        assertNull(contribution.getLastRejectedIncreaseAmount());
        assertNull(contribution.getLastRejectedIncreaseReason());
        assertNull(contribution.getLastRejectedIncreaseAt());
    }

    @Test
    @DisplayName("a new increase request clears the previous rejection")
    void newIncreaseRequestClearsThePreviousRejection() {
        GoalContributionEntity contribution = heldWithIncreaseRequested();
        contribution.applyRejected("INSUFFICIENT_BALANCE");

        contribution.requestIncrease(new BigDecimal("10.00"));

        assertEquals(GoalContributionStatus.INCREASE_REQUESTED, contribution.getStatus());
        assertNull(contribution.getLastRejectedIncreaseAmount());
        assertNull(contribution.getLastRejectedIncreaseReason());
        assertNull(contribution.getLastRejectedIncreaseAt());
    }

    private static GoalContributionEntity heldWithIncreaseRequested() {
        return GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalContributionStatus.INCREASE_REQUESTED)
                .holdId("hold-xyz")
                .confirmedAmount(new BigDecimal("60.00"))
                .pendingAmount(new BigDecimal("20.00"))
                .build();
    }

    @ParameterizedTest
    @EnumSource(value = GoalContributionStatus.class,
            names = {"HOLD_REQUESTED", "INCREASE_REQUESTED"},
            mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("applyRejected from non-in-flight states throws")
    void applyRejectedFromIllegalStatesThrows(GoalContributionStatus status) {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(status)
                .confirmedAmount(new BigDecimal("60.00"))
                .pendingAmount(new BigDecimal("20.00"))
                .build();

        assertThrows(IllegalGoalContributionStateTransitionException.class,
                contribution::applyRejected);
        assertEquals(status, contribution.getStatus());
    }

    @Test
    @DisplayName("markCharged transitions HELD to CHARGED")
    void markChargedTransitionsFromHeld() {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalContributionStatus.HELD)
                .confirmedAmount(new BigDecimal("100.00"))
                .pendingAmount(new BigDecimal("0.00"))
                .build();

        contribution.markCharged();

        assertEquals(GoalContributionStatus.CHARGED, contribution.getStatus());
    }

    @ParameterizedTest
    @EnumSource(value = GoalContributionStatus.class, names = "HELD", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("markCharged from non-HELD states throws")
    void markChargedFromIllegalStatesThrows(GoalContributionStatus status) {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(status)
                .build();

        assertThrows(IllegalGoalContributionStateTransitionException.class,
                contribution::markCharged);
    }

    @Test
    @DisplayName("markReleased transitions HELD to RELEASED")
    void markReleasedTransitionsFromHeld() {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalContributionStatus.HELD)
                .confirmedAmount(new BigDecimal("100.00"))
                .pendingAmount(new BigDecimal("0.00"))
                .build();

        contribution.markReleased();

        assertEquals(GoalContributionStatus.RELEASED, contribution.getStatus());
    }

    @ParameterizedTest
    @EnumSource(value = GoalContributionStatus.class, names = "HELD", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("markReleased from non-HELD states throws")
    void markReleasedFromIllegalStatesThrows(GoalContributionStatus status) {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(status)
                .build();

        assertThrows(IllegalGoalContributionStateTransitionException.class,
                contribution::markReleased);
    }

    @Test
    @DisplayName("markItemRequested transitions PENDING to ITEM_REQUESTED and sets itemRequestedAt")
    void markItemRequestedLifecycle() {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalContributionStatus.CHARGED)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();

        LocalDateTime requestTime = LocalDateTime.of(2026, 4, 10, 15, 30, 45, 123456789);
        contribution.markItemRequested(requestTime);

        assertEquals(GoalItemDeliveryStatus.ITEM_REQUESTED, contribution.getItemStatus());
        assertNotNull(contribution.getItemRequestedAt());
        assertEquals(0, contribution.getItemRequestedAt().getNano() % 1_000);
        assertEquals(requestTime.truncatedTo(java.time.temporal.ChronoUnit.MICROS),
                contribution.getItemRequestedAt());

        assertThrows(IllegalArgumentException.class, () -> contribution.markItemRequested(null));
    }

    @ParameterizedTest
    @EnumSource(value = GoalItemDeliveryStatus.class, names = "PENDING", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("markItemRequested from non-PENDING states throws")
    void markItemRequestedFromIllegalStatesThrows(GoalItemDeliveryStatus status) {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalContributionStatus.CHARGED)
                .itemStatus(status)
                .build();

        LocalDateTime now = LocalDateTime.now();
        assertThrows(IllegalGoalContributionStateTransitionException.class,
                () -> contribution.markItemRequested(now));
        assertEquals(status, contribution.getItemStatus());
    }

    @ParameterizedTest
    @EnumSource(value = GoalContributionStatus.class, names = "CHARGED", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("markItemRequested requires the contribution to be CHARGED")
    void markItemRequestedRequiresChargedContribution(GoalContributionStatus status) {
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(status)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();

        assertThrows(IllegalGoalContributionStateTransitionException.class,
                () -> contribution.markItemRequested(LocalDateTime.now()));
        assertEquals(GoalItemDeliveryStatus.PENDING, contribution.getItemStatus());
    }

    @Test
    @DisplayName("markItemCredited and markItemFailed transition ITEM_REQUESTED to terminal states")
    void itemTerminalTransitions() {
        GoalContributionEntity credited = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .itemStatus(GoalItemDeliveryStatus.ITEM_REQUESTED)
                .build();
        credited.markItemCredited();
        assertEquals(GoalItemDeliveryStatus.ITEM_CREDITED, credited.getItemStatus());

        GoalContributionEntity failed = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .itemStatus(GoalItemDeliveryStatus.ITEM_REQUESTED)
                .build();
        failed.markItemFailed();
        assertEquals(GoalItemDeliveryStatus.ITEM_FAILED, failed.getItemStatus());

        assertThrows(IllegalGoalContributionStateTransitionException.class,
                credited::markItemCredited);
        assertThrows(IllegalGoalContributionStateTransitionException.class,
                failed::markItemFailed);
    }

    @Test
    @DisplayName("markItemCredited corrects a failed delivery; a pending one cannot be credited (US-9474 T04)")
    void markItemCreditedCorrectsAFailedDelivery() {
        GoalContributionEntity failed = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .itemStatus(GoalItemDeliveryStatus.ITEM_FAILED)
                .build();
        failed.markItemCredited();
        assertEquals(GoalItemDeliveryStatus.ITEM_CREDITED, failed.getItemStatus());

        GoalContributionEntity pending = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
        assertThrows(IllegalGoalContributionStateTransitionException.class, pending::markItemCredited);
    }

    @Test
    @DisplayName("prePersist initializes amounts but requires explicit item status")
    void prePersistRequiresExplicitItemStatus() {
        GoalContributionEntity missingItemStatus = new GoalContributionEntity();

        assertThrows(IllegalArgumentException.class, missingItemStatus::prePersist);
        assertNotNull(missingItemStatus.getCreatedAt());
        assertNotNull(missingItemStatus.getUpdatedAt());
        assertEquals(new BigDecimal("0.00"), missingItemStatus.getConfirmedAmount());
        assertEquals(new BigDecimal("0.00"), missingItemStatus.getPendingAmount());

        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .itemStatus(GoalItemDeliveryStatus.NOT_APPLICABLE)
                .build();
        contribution.prePersist();

        assertNotNull(contribution.getCreatedAt());
        assertNotNull(contribution.getUpdatedAt());
        assertEquals(new BigDecimal("0.00"), contribution.getConfirmedAmount());
        assertEquals(new BigDecimal("0.00"), contribution.getPendingAmount());
        assertEquals(GoalItemDeliveryStatus.NOT_APPLICABLE, contribution.getItemStatus());
        assertEquals(0, contribution.getCreatedAt().getNano() % 1_000);
    }

    @Test
    @DisplayName("prePersist preserves explicit values and validates amounts")
    void prePersistPreservesExplicitValuesAndValidatesAmounts() {
        LocalDateTime created = LocalDateTime.of(2026, 3, 1, 10, 0);
        LocalDateTime updated = LocalDateTime.of(2026, 3, 1, 10, 5);
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .createdAt(created)
                .updatedAt(updated)
                .confirmedAmount(new BigDecimal("50.0"))
                .pendingAmount(new BigDecimal("25.0"))
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();

        contribution.prePersist();

        assertEquals(created, contribution.getCreatedAt());
        assertEquals(updated, contribution.getUpdatedAt());
        assertEquals(new BigDecimal("50.00"), contribution.getConfirmedAmount());
        assertEquals(new BigDecimal("25.00"), contribution.getPendingAmount());
        assertEquals(GoalItemDeliveryStatus.PENDING, contribution.getItemStatus());

        GoalContributionEntity invalid = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(new BigDecimal("-10.00"))
                .pendingAmount(BigDecimal.ZERO)
                .build();
        assertThrows(IllegalArgumentException.class, invalid::prePersist);
    }

    @Test
    @DisplayName("preUpdate refreshes updatedAt and validates amount invariants")
    void preUpdateRefreshesTimestampAndValidatesAmounts() {
        LocalDateTime oldUpdatedAt = LocalDateTime.of(2026, 1, 1, 0, 0);
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .updatedAt(oldUpdatedAt)
                .confirmedAmount(new BigDecimal("100.00"))
                .pendingAmount(BigDecimal.ZERO)
                .itemStatus(GoalItemDeliveryStatus.NOT_APPLICABLE)
                .build();

        contribution.preUpdate();
        assertTrue(contribution.getUpdatedAt().isAfter(oldUpdatedAt));

        GoalContributionEntity broken = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(new BigDecimal("100.00"))
                .pendingAmount(new BigDecimal("-5.00"))
                .build();
        assertThrows(IllegalArgumentException.class, broken::preUpdate);
    }

    @Test
    @DisplayName("builder, getters, setters, and schema constants match specification")
    void builderGettersAndConstantsMatchSpec() {
        assertEquals("uk_goal_contribution_goal_student",
                GoalContributionEntity.GOAL_STUDENT_CONSTRAINT);
        assertEquals("idx_goal_contribution_hold_id",
                GoalContributionEntity.HOLD_ID_INDEX);
        assertEquals(OrderEntity.PRICE_PRECISION,
                GoalContributionEntity.PRICE_PRECISION);
        assertEquals(OrderEntity.PRICE_SCALE,
                GoalContributionEntity.PRICE_SCALE);

        LocalDateTime now = LocalDateTime.now();
        GoalContributionEntity entity = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(5L)
                .goalId(12L)
                .studentId("student-99")
                .holdId("hold-abc-123")
                .confirmedAmount(new BigDecimal("200.00"))
                .pendingAmount(new BigDecimal("50.00"))
                .status(GoalContributionStatus.INCREASE_REQUESTED)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .itemRequestedAt(now)
                .version(2L)
                .build();

        assertEquals(5L, entity.getId());
        assertEquals(12L, entity.getGoalId());
        assertEquals("student-99", entity.getStudentId());
        assertEquals("hold-abc-123", entity.getHoldId());
        assertEquals(new BigDecimal("200.00"), entity.getConfirmedAmount());
        assertEquals(new BigDecimal("50.00"), entity.getPendingAmount());
        assertEquals(GoalContributionStatus.INCREASE_REQUESTED, entity.getStatus());
        assertEquals(GoalItemDeliveryStatus.PENDING, entity.getItemStatus());
        assertEquals(now, entity.getItemRequestedAt());
        assertEquals(2L, entity.getVersion());
        assertEquals(new BigDecimal("10.00"),
                GoalContributionEntity.normalizeAmount(new BigDecimal("10.0")));
    }
}
