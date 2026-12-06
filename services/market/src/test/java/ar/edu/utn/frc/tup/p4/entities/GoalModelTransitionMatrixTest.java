package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.exceptions.IllegalGoalStateTransitionException;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Cross-cutting exhaustive transition matrix tests for collective goals and
 * contribution entities (US-9464 T06 / Task-9490, CA1 and CA2).
 *
 * <p>Verifies every ordered pair of {@link GoalStatus} (49 pairs),
 * {@link GoalContributionStatus} (36 pairs), and {@link GoalItemDeliveryStatus}
 * (25 pairs) against their canonical transition tables, plus explicit samples
 * of forbidden transitions and domain methods requested by Taiga #9490.</p>
 */
@DisplayName("Goal model exhaustive transition matrices (US-9464 T06)")
class GoalModelTransitionMatrixTest {

    private static final Map<GoalStatus, Set<GoalStatus>> EXPECTED_GOAL_TRANSITIONS =
            buildExpectedGoalTransitions();

    private static final Map<GoalContributionStatus, Set<GoalContributionStatus>> EXPECTED_CONTRIBUTION_TRANSITIONS =
            buildExpectedContributionTransitions();

    private static final Map<GoalItemDeliveryStatus, Set<GoalItemDeliveryStatus>> EXPECTED_ITEM_TRANSITIONS =
            buildExpectedItemTransitions();

    private static BigDecimal bd(long val) {
        return BigDecimal.valueOf(val).setScale(GoalEntity.PRICE_SCALE, RoundingMode.HALF_UP);
    }

    private static Map<GoalStatus, Set<GoalStatus>> buildExpectedGoalTransitions() {
        Map<GoalStatus, Set<GoalStatus>> map = new EnumMap<>(GoalStatus.class);
        map.put(GoalStatus.DRAFT, EnumSet.of(GoalStatus.OPEN));
        map.put(GoalStatus.OPEN, EnumSet.of(
                GoalStatus.SETTLING,
                GoalStatus.FAILED,
                GoalStatus.FORFEITING,
                GoalStatus.CANCELLED));
        map.put(GoalStatus.SETTLING, EnumSet.of(
                GoalStatus.FUNDED,
                GoalStatus.OPEN,
                GoalStatus.FAILED,
                GoalStatus.CANCELLED,
                GoalStatus.FORFEITING));
        map.put(GoalStatus.FORFEITING, EnumSet.of(GoalStatus.FAILED, GoalStatus.CANCELLED));
        map.put(GoalStatus.FUNDED, Collections.emptySet());
        map.put(GoalStatus.FAILED, Collections.emptySet());
        map.put(GoalStatus.CANCELLED, Collections.emptySet());
        return Collections.unmodifiableMap(map);
    }

    private static Map<GoalContributionStatus, Set<GoalContributionStatus>> buildExpectedContributionTransitions() {
        Map<GoalContributionStatus, Set<GoalContributionStatus>> map =
                new EnumMap<>(GoalContributionStatus.class);
        map.put(GoalContributionStatus.HOLD_REQUESTED,
                EnumSet.of(GoalContributionStatus.HELD, GoalContributionStatus.REJECTED));
        map.put(GoalContributionStatus.REJECTED,
                EnumSet.of(GoalContributionStatus.HOLD_REQUESTED));
        map.put(GoalContributionStatus.HELD,
                EnumSet.of(
                        GoalContributionStatus.INCREASE_REQUESTED,
                        GoalContributionStatus.CHARGED,
                        GoalContributionStatus.RELEASED));
        map.put(GoalContributionStatus.INCREASE_REQUESTED,
                EnumSet.of(GoalContributionStatus.HELD));
        map.put(GoalContributionStatus.CHARGED, Collections.emptySet());
        map.put(GoalContributionStatus.RELEASED, Collections.emptySet());
        return Collections.unmodifiableMap(map);
    }

    private static Map<GoalItemDeliveryStatus, Set<GoalItemDeliveryStatus>> buildExpectedItemTransitions() {
        Map<GoalItemDeliveryStatus, Set<GoalItemDeliveryStatus>> map =
                new EnumMap<>(GoalItemDeliveryStatus.class);
        map.put(GoalItemDeliveryStatus.NOT_APPLICABLE, Collections.emptySet());
        map.put(GoalItemDeliveryStatus.PENDING,
                EnumSet.of(GoalItemDeliveryStatus.ITEM_REQUESTED));
        map.put(GoalItemDeliveryStatus.ITEM_REQUESTED,
                EnumSet.of(GoalItemDeliveryStatus.ITEM_CREDITED, GoalItemDeliveryStatus.ITEM_FAILED));
        map.put(GoalItemDeliveryStatus.ITEM_CREDITED, Collections.emptySet());
        map.put(GoalItemDeliveryStatus.ITEM_FAILED, EnumSet.of(GoalItemDeliveryStatus.ITEM_CREDITED));
        return Collections.unmodifiableMap(map);
    }

    static Stream<Arguments> allGoalStatusPairs() {
        List<Arguments> args = new ArrayList<>(GoalStatus.values().length * GoalStatus.values().length);
        for (GoalStatus source : GoalStatus.values()) {
            Set<GoalStatus> allowed = EXPECTED_GOAL_TRANSITIONS.get(source);
            for (GoalStatus target : GoalStatus.values()) {
                args.add(Arguments.of(source, target, allowed.contains(target)));
            }
        }
        return args.stream();
    }

    static Stream<Arguments> allContributionStatusPairs() {
        List<Arguments> args = new ArrayList<>(
                GoalContributionStatus.values().length * GoalContributionStatus.values().length);
        for (GoalContributionStatus source : GoalContributionStatus.values()) {
            Set<GoalContributionStatus> allowed = EXPECTED_CONTRIBUTION_TRANSITIONS.get(source);
            for (GoalContributionStatus target : GoalContributionStatus.values()) {
                args.add(Arguments.of(source, target, allowed.contains(target)));
            }
        }
        return args.stream();
    }

    static Stream<Arguments> allItemDeliveryStatusPairs() {
        List<Arguments> args = new ArrayList<>(
                GoalItemDeliveryStatus.values().length * GoalItemDeliveryStatus.values().length);
        for (GoalItemDeliveryStatus source : GoalItemDeliveryStatus.values()) {
            Set<GoalItemDeliveryStatus> allowed = EXPECTED_ITEM_TRANSITIONS.get(source);
            for (GoalItemDeliveryStatus target : GoalItemDeliveryStatus.values()) {
                args.add(Arguments.of(source, target, allowed.contains(target)));
            }
        }
        return args.stream();
    }

    @ParameterizedTest(name = "GoalEntity transition: {0} -> {1} (allowed={2})")
    @MethodSource("allGoalStatusPairs")
    void goalEntity_transitionMatrix_shouldEnforceCanonicalTable(
            GoalStatus source, GoalStatus target, boolean allowed) {
        LocalDateTime initialUpdatedAt = LocalDateTime.of(2026, 1, 15, 10, 0);
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(source)
                .updatedAt(initialUpdatedAt)
                .build();

        if (allowed) {
            goal.transitionTo(target);

            assertEquals(target, goal.getStatus());
            assertNotNull(goal.getUpdatedAt());
            assertTrue(goal.getUpdatedAt().isAfter(initialUpdatedAt));
            if (target == GoalStatus.OPEN) {
                assertNotNull(goal.getPublishedAt());
            } else {
                assertNull(goal.getPublishedAt());
            }
        } else {
            IllegalGoalStateTransitionException ex = assertThrows(
                    IllegalGoalStateTransitionException.class,
                    () -> goal.transitionTo(target));

            assertSame(source, ex.getCurrent());
            assertSame(target, ex.getTarget());
            assertSame(source, goal.getStatus());
            assertEquals(initialUpdatedAt, goal.getUpdatedAt());
        }
    }

    @ParameterizedTest(name = "GoalContributionEntity status transition: {0} -> {1} (allowed={2})")
    @MethodSource("allContributionStatusPairs")
    void goalContributionEntity_statusTransitionMatrix_shouldEnforceCanonicalTable(
            GoalContributionStatus source, GoalContributionStatus target, boolean allowed) {
        assertEquals(allowed, source.canTransitionTo(target));
    }

    @ParameterizedTest(name = "GoalContributionEntity item delivery transition: {0} -> {1} (allowed={2})")
    @MethodSource("allItemDeliveryStatusPairs")
    void goalContributionEntity_itemDeliveryTransitionMatrix_shouldEnforceCanonicalTable(
            GoalItemDeliveryStatus source, GoalItemDeliveryStatus target, boolean allowed) {
        assertEquals(allowed, source.canTransitionTo(target));
    }

    @Test
    @DisplayName("Sample forbidden transitions explicitly requested by Taiga #9490 through domain methods")
    void forbiddenTransitions_throughDomainMethods_shouldBeRejected() {
        // OPEN -> FUNDED (cannot jump directly to FUNDED without settling)
        GoalEntity openGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(GoalStatus.OPEN).build();
        assertThrows(IllegalGoalStateTransitionException.class, openGoal::markFunded);
        assertEquals(GoalStatus.OPEN, openGoal.getStatus());

        // FUNDED -> OPEN (terminal state cannot be reopened)
        GoalEntity fundedGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(GoalStatus.FUNDED).build();
        assertThrows(IllegalGoalStateTransitionException.class, fundedGoal::reopenAfterRejectedCharge);
        assertThrows(IllegalGoalStateTransitionException.class, fundedGoal::publish);
        assertEquals(GoalStatus.FUNDED, fundedGoal.getStatus());

        // FAILED -> CANCELLED (terminal state cannot be cancelled)
        GoalEntity failedGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(GoalStatus.FAILED).build();
        assertThrows(IllegalGoalStateTransitionException.class, failedGoal::cancel);
        assertEquals(GoalStatus.FAILED, failedGoal.getStatus());

        // DRAFT -> SETTLING (draft cannot settle without being published first)
        GoalEntity draftGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(GoalStatus.DRAFT).build();
        assertThrows(IllegalGoalStateTransitionException.class, draftGoal::startSettling);
        assertEquals(GoalStatus.DRAFT, draftGoal.getStatus());
    }

    @Test
    @DisplayName("Discard is only allowed while in DRAFT status; marks deleted=true without changing status")
    void discard_onlyAllowedInDraft() {
        GoalEntity draft = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.DRAFT)
                .deleted(false)
                .build();
        draft.discard();

        assertTrue(draft.getDeleted());
        assertEquals(GoalStatus.DRAFT, draft.getStatus());

        for (GoalStatus nonDraft : GoalStatus.values()) {
            if (nonDraft == GoalStatus.DRAFT) {
                continue;
            }
            GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                    .status(nonDraft)
                    .deleted(false)
                    .build();
            assertThrows(IllegalGoalStateTransitionException.class, goal::discard);
            assertFalse(goal.getDeleted());
            assertEquals(nonDraft, goal.getStatus());
        }
    }

    @Test
    @DisplayName("GoalEntity domain methods enforce valid lifecycle transitions")
    void allowedTransitions_throughDomainMethods() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.DRAFT)
                .deleted(false)
                .build();

        LocalDateTime publishedAt = LocalDateTime.of(2026, 10, 16, 12, 0);
        goal.publish(publishedAt);
        assertEquals(GoalStatus.OPEN, goal.getStatus());
        assertEquals(publishedAt, goal.getPublishedAt());

        goal.startSettling();
        assertEquals(GoalStatus.SETTLING, goal.getStatus());

        goal.reopenAfterRejectedCharge();
        assertEquals(GoalStatus.OPEN, goal.getStatus());

        goal.startSettling();
        goal.markFunded();
        assertEquals(GoalStatus.FUNDED, goal.getStatus());

        // OPEN -> FORFEITING -> FAILED
        GoalEntity forfeitingGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(GoalStatus.OPEN).build();
        forfeitingGoal.startForfeiting();
        assertEquals(GoalStatus.FORFEITING, forfeitingGoal.getStatus());
        forfeitingGoal.fail();
        assertEquals(GoalStatus.FAILED, forfeitingGoal.getStatus());

        // OPEN -> CANCELLED
        GoalEntity cancelGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(GoalStatus.OPEN).build();
        cancelGoal.cancel();
        assertEquals(GoalStatus.CANCELLED, cancelGoal.getStatus());
    }

    @Test
    @DisplayName("GoalContributionEntity domain methods enforce transition rules and amount preservation on rejection")
    void goalContribution_domainMethods_transitionsAndRejections() {
        // Initial hold request: null -> HOLD_REQUESTED
        GoalContributionEntity contribution = GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .goalId(1L)
                .studentId("student-matrix-1")
                .confirmedAmount(bd(0))
                .pendingAmount(bd(0))
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
        contribution.requestHold(bd(100));
        assertEquals(GoalContributionStatus.HOLD_REQUESTED, contribution.getStatus());
        assertEquals(bd(100), contribution.getPendingAmount());
        assertEquals(bd(0), contribution.getConfirmedAmount());

        // Rejection from Accounting: HOLD_REQUESTED -> REJECTED (amounts reset to 0)
        contribution.applyRejected();
        assertEquals(GoalContributionStatus.REJECTED, contribution.getStatus());
        assertEquals(bd(0), contribution.getPendingAmount());
        assertEquals(bd(0), contribution.getConfirmedAmount());

        // Retry on the same row: REJECTED -> HOLD_REQUESTED (Taiga #9490)
        contribution.requestHold(bd(100));
        assertEquals(GoalContributionStatus.HOLD_REQUESTED, contribution.getStatus());
        assertEquals(bd(100), contribution.getPendingAmount());

        // Accounting confirmation: HOLD_REQUESTED -> HELD
        contribution.applyHeld("hold-123", bd(100));
        assertEquals(GoalContributionStatus.HELD, contribution.getStatus());
        assertEquals(bd(100), contribution.getConfirmedAmount());
        assertEquals(bd(0), contribution.getPendingAmount());
        assertEquals("hold-123", contribution.getHoldId());

        // Hold increase: HELD -> INCREASE_REQUESTED
        contribution.requestIncrease(bd(50));
        assertEquals(GoalContributionStatus.INCREASE_REQUESTED, contribution.getStatus());
        assertEquals(bd(50), contribution.getPendingAmount());
        assertEquals(bd(100), contribution.getConfirmedAmount());

        // Rejection of increase: INCREASE_REQUESTED -> HELD keeping confirmed amount intact (Taiga #9490)
        contribution.applyRejected();
        assertEquals(GoalContributionStatus.HELD, contribution.getStatus());
        assertEquals(bd(100), contribution.getConfirmedAmount());
        assertEquals(bd(0), contribution.getPendingAmount());

        // Second increase and confirmation: HELD -> INCREASE_REQUESTED -> HELD (150)
        contribution.requestIncrease(bd(50));
        contribution.applyHeld("hold-123", bd(150));
        assertEquals(GoalContributionStatus.HELD, contribution.getStatus());
        assertEquals(bd(150), contribution.getConfirmedAmount());

        // Goal funded: HELD -> CHARGED
        contribution.markCharged();
        assertEquals(GoalContributionStatus.CHARGED, contribution.getStatus());

        // Item delivery progression: PENDING -> ITEM_REQUESTED -> ITEM_CREDITED
        LocalDateTime now = LocalDateTime.of(2026, 10, 16, 14, 0);
        contribution.markItemRequested(now);
        assertEquals(GoalItemDeliveryStatus.ITEM_REQUESTED, contribution.getItemStatus());
        assertEquals(now, contribution.getItemRequestedAt());

        contribution.markItemCredited();
        assertEquals(GoalItemDeliveryStatus.ITEM_CREDITED, contribution.getItemStatus());
    }
}
