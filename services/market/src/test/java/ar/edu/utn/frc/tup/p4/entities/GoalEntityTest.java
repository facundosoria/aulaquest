package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.exceptions.IllegalGoalStateTransitionException;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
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
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("GoalEntity unit tests")
class GoalEntityTest {

    private static final Map<GoalStatus, Set<GoalStatus>> EXPECTED_TRANSITIONS = buildExpectedTransitions();

    private static BigDecimal bd(long val) {
        return BigDecimal.valueOf(val).setScale(GoalEntity.PRICE_SCALE, RoundingMode.HALF_UP);
    }

    private static BigDecimal bd(String val) {
        return new BigDecimal(val).setScale(GoalEntity.PRICE_SCALE, RoundingMode.HALF_UP);
    }

    private static Map<GoalStatus, Set<GoalStatus>> buildExpectedTransitions() {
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
        map.put(GoalStatus.FUNDED, EnumSet.noneOf(GoalStatus.class));
        map.put(GoalStatus.FAILED, EnumSet.noneOf(GoalStatus.class));
        map.put(GoalStatus.CANCELLED, EnumSet.noneOf(GoalStatus.class));
        return map;
    }

    static Stream<Arguments> validTransitions() {
        List<Arguments> args = new ArrayList<>();
        for (Map.Entry<GoalStatus, Set<GoalStatus>> entry : EXPECTED_TRANSITIONS.entrySet()) {
            for (GoalStatus target : entry.getValue()) {
                args.add(Arguments.of(entry.getKey(), target));
            }
        }
        return args.stream();
    }

    static Stream<Arguments> invalidTransitions() {
        List<Arguments> args = new ArrayList<>();
        for (GoalStatus source : GoalStatus.values()) {
            Set<GoalStatus> allowed = EXPECTED_TRANSITIONS.get(source);
            for (GoalStatus target : GoalStatus.values()) {
                if (!allowed.contains(target)) {
                    args.add(Arguments.of(source, target));
                }
            }
        }
        return args.stream();
    }

    @ParameterizedTest(name = "{0} -> {1} succeeds and updates status and updatedAt")
    @MethodSource("validTransitions")
    void transitionToAllowedTargetUpdatesStatusAndTimestamp(GoalStatus source, GoalStatus target) {
        LocalDateTime initialUpdatedAt = LocalDateTime.of(2026, 1, 1, 10, 0);
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(source)
                .updatedAt(initialUpdatedAt)
                .build();

        goal.transitionTo(target);

        assertEquals(target, goal.getStatus());
        assertNotNull(goal.getUpdatedAt());
        assertTrue(goal.getUpdatedAt().isAfter(initialUpdatedAt));
        if (target == GoalStatus.OPEN) {
            assertNotNull(goal.getPublishedAt());
        } else {
            assertNull(goal.getPublishedAt());
        }
    }

    @Test
    @DisplayName("transitionTo(OPEN) preserves existing publishedAt when reopening from SETTLING")
    void transitionToOpenPreservesExistingPublishedAt() {
        LocalDateTime originalPublishedAt = LocalDateTime.of(2026, 2, 10, 12, 0);
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.SETTLING)
                .publishedAt(originalPublishedAt)
                .build();

        goal.transitionTo(GoalStatus.OPEN);

        assertEquals(GoalStatus.OPEN, goal.getStatus());
        assertEquals(originalPublishedAt, goal.getPublishedAt());
    }

    @ParameterizedTest(name = "{0} -> {1} throws IllegalGoalStateTransitionException and preserves state")
    @MethodSource("invalidTransitions")
    void transitionToDisallowedTargetThrowsAndPreservesState(GoalStatus source, GoalStatus target) {
        LocalDateTime initialUpdatedAt = LocalDateTime.of(2026, 1, 1, 10, 0);
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(source)
                .updatedAt(initialUpdatedAt)
                .build();

        IllegalGoalStateTransitionException ex = assertThrows(
                IllegalGoalStateTransitionException.class,
                () -> goal.transitionTo(target));

        assertSame(source, ex.getCurrent());
        assertSame(target, ex.getTarget());
        assertSame(source, goal.getStatus());
        assertEquals(initialUpdatedAt, goal.getUpdatedAt());
    }

    @ParameterizedTest
    @EnumSource(GoalStatus.class)
    @DisplayName("transitionTo(null) throws IllegalGoalStateTransitionException from any state")
    void transitionToNullThrowsFromAnyState(GoalStatus source) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(source).build();

        IllegalGoalStateTransitionException ex = assertThrows(
                IllegalGoalStateTransitionException.class,
                () -> goal.transitionTo(null));

        assertSame(source, ex.getCurrent());
        assertNull(ex.getTarget());
        assertSame(source, goal.getStatus());
    }

    @Test
    @DisplayName("transitionTo throws IllegalGoalStateTransitionException when current status is null")
    void transitionToWhenCurrentStatusIsNullThrows() {
        GoalEntity goal = new GoalEntity();

        IllegalGoalStateTransitionException ex = assertThrows(
                IllegalGoalStateTransitionException.class,
                () -> goal.transitionTo(GoalStatus.OPEN));

        assertNull(ex.getCurrent());
        assertSame(GoalStatus.OPEN, ex.getTarget());
        assertNull(goal.getStatus());
    }

    @Test
    @DisplayName("publish(LocalDateTime) moves DRAFT goal to OPEN and sets publishedAt to given timestamp")
    void publishWithTimestampFromDraftMovesToOpenAndSetsPublishedAt() {
        LocalDateTime customNow = LocalDateTime.of(2026, 5, 20, 14, 30);
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.DRAFT)
                .build();

        goal.publish(customNow);

        assertEquals(GoalStatus.OPEN, goal.getStatus());
        assertEquals(customNow, goal.getPublishedAt());
        assertNotNull(goal.getUpdatedAt());
    }

    @Test
    @DisplayName("publish(LocalDateTime) rejects null timestamp")
    void publishWithTimestampRejectsNullTimestamp() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(GoalStatus.DRAFT).build();

        assertThrows(IllegalArgumentException.class, () -> goal.publish(null));
        assertEquals(GoalStatus.DRAFT, goal.getStatus());
    }

    @ParameterizedTest
    @EnumSource(value = GoalStatus.class, names = "DRAFT", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("publish(LocalDateTime) from non-DRAFT states throws IllegalGoalStateTransitionException")
    void publishWithTimestampFromNonDraftStatesThrows(GoalStatus status) {
        LocalDateTime customNow = LocalDateTime.of(2026, 5, 20, 14, 30);
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(status).build();

        assertThrows(IllegalGoalStateTransitionException.class, () -> goal.publish(customNow));
        assertEquals(status, goal.getStatus());
    }

    @Test
    @DisplayName("publish() no-arg transitions DRAFT goal to OPEN and sets publishedAt")
    void publishNoArgFromDraftMovesToOpenAndSetsPublishedAt() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.DRAFT)
                .build();

        goal.publish();

        assertEquals(GoalStatus.OPEN, goal.getStatus());
        assertNotNull(goal.getPublishedAt());
        assertNotNull(goal.getUpdatedAt());
    }

    @ParameterizedTest
    @EnumSource(value = GoalStatus.class, names = "DRAFT", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("publish() no-arg from non-DRAFT states throws IllegalGoalStateTransitionException")
    void publishNoArgFromNonDraftStatesThrows(GoalStatus status) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(status).build();

        assertThrows(IllegalGoalStateTransitionException.class, goal::publish);
        assertEquals(status, goal.getStatus());
    }

    @Test
    @DisplayName("startSettling() transitions OPEN goal to SETTLING")
    void startSettlingFromOpenMovesToSettling() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(GoalStatus.OPEN).build();

        goal.startSettling();

        assertEquals(GoalStatus.SETTLING, goal.getStatus());
    }

    @ParameterizedTest
    @EnumSource(value = GoalStatus.class, names = "OPEN", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("startSettling() from non-OPEN states throws IllegalGoalStateTransitionException")
    void startSettlingFromNonOpenStatesThrows(GoalStatus status) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(status).build();

        assertThrows(IllegalGoalStateTransitionException.class, goal::startSettling);
        assertEquals(status, goal.getStatus());
    }

    @Test
    @DisplayName("markFunded() transitions SETTLING goal to FUNDED")
    void markFundedFromSettlingMovesToFunded() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(GoalStatus.SETTLING).build();

        goal.markFunded();

        assertEquals(GoalStatus.FUNDED, goal.getStatus());
    }

    @ParameterizedTest
    @EnumSource(value = GoalStatus.class, names = "SETTLING", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("markFunded() from non-SETTLING states throws IllegalGoalStateTransitionException")
    void markFundedFromNonSettlingStatesThrows(GoalStatus status) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(status).build();

        assertThrows(IllegalGoalStateTransitionException.class, goal::markFunded);
        assertEquals(status, goal.getStatus());
    }

    @Test
    @DisplayName("reopenAfterRejectedCharge() transitions SETTLING goal back to OPEN and preserves publishedAt")
    void reopenAfterRejectedChargeFromSettlingMovesToOpenAndPreservesPublishedAt() {
        LocalDateTime originalPublishedAt = LocalDateTime.of(2026, 2, 10, 12, 0);
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.SETTLING)
                .publishedAt(originalPublishedAt)
                .build();

        goal.reopenAfterRejectedCharge();

        assertEquals(GoalStatus.OPEN, goal.getStatus());
        assertEquals(originalPublishedAt, goal.getPublishedAt());
    }

    @ParameterizedTest
    @EnumSource(value = GoalStatus.class, names = "SETTLING", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("reopenAfterRejectedCharge() from non-SETTLING states throws IllegalGoalStateTransitionException")
    void reopenAfterRejectedChargeFromNonSettlingStatesThrows(GoalStatus status) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(status).build();

        assertThrows(IllegalGoalStateTransitionException.class, goal::reopenAfterRejectedCharge);
        assertEquals(status, goal.getStatus());
    }

    @Test
    @DisplayName("startForfeiting() transitions OPEN goal to FORFEITING")
    void startForfeitingFromOpenMovesToForfeiting() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(GoalStatus.OPEN).build();

        goal.startForfeiting();

        assertEquals(GoalStatus.FORFEITING, goal.getStatus());
    }

    @Test
    @DisplayName("startForfeiting() transitions a SETTLING goal whose charge was rejected after closing to "
            + "FORFEITING (US-9474 T02)")
    void startForfeitingFromSettlingMovesToForfeiting() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(GoalStatus.SETTLING).build();

        goal.startForfeiting();

        assertEquals(GoalStatus.FORFEITING, goal.getStatus());
    }

    @ParameterizedTest
    @EnumSource(value = GoalStatus.class, names = {"OPEN", "SETTLING"}, mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("startForfeiting() from states other than OPEN or SETTLING throws IllegalGoalStateTransitionException")
    void startForfeitingFromNonOpenStatesThrows(GoalStatus status) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(status).build();

        assertThrows(IllegalGoalStateTransitionException.class, goal::startForfeiting);
        assertEquals(status, goal.getStatus());
    }

    @ParameterizedTest
    @EnumSource(value = GoalStatus.class, names = {"OPEN", "SETTLING", "FORFEITING"})
    @DisplayName("fail() transitions OPEN, SETTLING, or FORFEITING goals to FAILED")
    void failFromAllowedStatesMovesToFailed(GoalStatus status) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(status).build();

        goal.fail();

        assertEquals(GoalStatus.FAILED, goal.getStatus());
    }

    @ParameterizedTest
    @EnumSource(value = GoalStatus.class, names = {"DRAFT", "FUNDED", "FAILED", "CANCELLED"})
    @DisplayName("fail() from disallowed states throws IllegalGoalStateTransitionException")
    void failFromDisallowedStatesThrows(GoalStatus status) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(status).build();

        assertThrows(IllegalGoalStateTransitionException.class, goal::fail);
        assertEquals(status, goal.getStatus());
    }

    @Test
    @DisplayName("cancel() transitions OPEN goal to CANCELLED")
    void cancelFromOpenMovesToCancelled() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(GoalStatus.OPEN).build();

        goal.cancel();

        assertEquals(GoalStatus.CANCELLED, goal.getStatus());
    }

    @ParameterizedTest
    @EnumSource(value = GoalStatus.class, names = "OPEN", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("cancel() without cancelPending from non-OPEN states throws IllegalGoalStateTransitionException")
    void cancelFromNonOpenStatesWithoutCancelPendingThrows(GoalStatus status) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(status).cancelPending(false).build();

        assertThrows(IllegalGoalStateTransitionException.class, goal::cancel);
        assertEquals(status, goal.getStatus());
    }

    @ParameterizedTest
    @EnumSource(value = GoalStatus.class, names = {"SETTLING", "FORFEITING"})
    @DisplayName("cancel() with cancelPending=true transitions SETTLING and FORFEITING goals to CANCELLED")
    void cancel_withCancelPendingAllowedOnSettlingAndForfeiting(GoalStatus status) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(status).cancelPending(true).build();

        goal.cancel();

        assertEquals(GoalStatus.CANCELLED, goal.getStatus());
    }

    @ParameterizedTest
    @EnumSource(value = GoalStatus.class, names = {"SETTLING", "FORFEITING"})
    @DisplayName("markCancelPending() sets cancelPending=true on SETTLING or FORFEITING goals")
    void markCancelPending_allowedOnSettlingAndForfeiting(GoalStatus status) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(status).cancelPending(false).build();
        goal.markCancelPending();
        assertTrue(goal.getCancelPending());
    }

    @ParameterizedTest
    @EnumSource(value = GoalStatus.class, names = {"SETTLING", "FORFEITING"},
            mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("markCancelPending() throws IllegalStateException on other states")
    void markCancelPending_disallowedOnOtherStates(GoalStatus status) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).status(status).cancelPending(false).build();
        assertThrows(IllegalStateException.class, goal::markCancelPending);
        assertFalse(goal.getCancelPending());
    }

    @Test
    @DisplayName("discard() marks DRAFT goal as deleted without changing status")
    void discardFromDraftSetsDeletedTrueAndKeepsDraftStatus() {
        LocalDateTime initialUpdatedAt = LocalDateTime.of(2026, 1, 1, 8, 0);
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.DRAFT)
                .deleted(false)
                .updatedAt(initialUpdatedAt)
                .build();

        goal.discard();

        assertTrue(goal.getDeleted());
        assertEquals(GoalStatus.DRAFT, goal.getStatus());
        assertTrue(goal.getUpdatedAt().isAfter(initialUpdatedAt));
    }

    @ParameterizedTest
    @EnumSource(value = GoalStatus.class, names = "DRAFT", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("discard() from non-DRAFT state throws IllegalGoalStateTransitionException and keeps deleted false")
    void discardFromNonDraftStateThrows(GoalStatus status) {
        LocalDateTime initialUpdatedAt = LocalDateTime.of(2026, 1, 1, 8, 0);
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(status)
                .deleted(false)
                .updatedAt(initialUpdatedAt)
                .build();

        IllegalGoalStateTransitionException ex = assertThrows(
                IllegalGoalStateTransitionException.class,
                goal::discard);

        assertSame(status, ex.getCurrent());
        assertNull(ex.getTarget());
        assertTrue(ex.getMessage().contains("DRAFT"));
        assertFalse(goal.getDeleted());
        assertEquals(status, goal.getStatus());
        assertEquals(initialUpdatedAt, goal.getUpdatedAt());
    }

    @Test
    @DisplayName("discard() when status is null throws IllegalGoalStateTransitionException")
    void discardWhenStatusIsNullThrows() {
        GoalEntity goal = new GoalEntity();

        assertThrows(IllegalGoalStateTransitionException.class, goal::discard);
        assertNull(goal.getDeleted());
    }

    @Test
    @DisplayName("commit(amount) increments committedAmount")
    void commitIncrementsCommittedAmount() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(100))
                .committedAmount(bd(20))
                .build();

        goal.commit(bd(30));

        assertEquals(bd(50), goal.getCommittedAmount());
    }

    @Test
    @DisplayName("commit(amount) boundary: exactly reaches targetAmount")
    void commitBoundaryExactlyReachesTarget() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(100))
                .committedAmount(bd(50))
                .build();

        goal.commit(bd(50));

        assertEquals(bd(100), goal.getCommittedAmount());
    }

    @Test
    @DisplayName("commit(amount) boundary: one cent over target throws IllegalArgumentException")
    void commitBoundaryOneCentOverTargetThrows() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(100))
                .committedAmount(bd(50))
                .build();

        assertThrows(IllegalArgumentException.class, () -> goal.commit(bd("50.01")));
        assertEquals(bd(50), goal.getCommittedAmount());
    }

    @Test
    @DisplayName("commit(amount) rejects null, zero, or negative amounts")
    void commitRejectsNullZeroOrNegativeAmount() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(100))
                .committedAmount(bd(10))
                .build();

        assertThrows(IllegalArgumentException.class, () -> goal.commit(null));
        assertThrows(IllegalArgumentException.class, () -> goal.commit(BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> goal.commit(bd(-5)));
        assertEquals(bd(10), goal.getCommittedAmount());
    }

    @Test
    @DisplayName("uncommit(amount) decrements committedAmount")
    void uncommitDecrementsCommittedAmount() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(100))
                .committedAmount(bd(60))
                .confirmedAmount(bd(20))
                .build();

        goal.uncommit(bd(25));

        assertEquals(bd(35), goal.getCommittedAmount());
    }

    @Test
    @DisplayName("uncommit(amount) boundary: exactly reaches confirmedAmount")
    void uncommitBoundaryExactlyReachesConfirmed() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(100))
                .committedAmount(bd(50))
                .confirmedAmount(bd(20))
                .build();

        goal.uncommit(bd(30));

        assertEquals(bd(20), goal.getCommittedAmount());
    }

    @Test
    @DisplayName("uncommit(amount) boundary: uncommitting below confirmedAmount throws IllegalArgumentException")
    void uncommitBoundaryBelowConfirmedThrows() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(100))
                .committedAmount(bd(50))
                .confirmedAmount(bd(20))
                .build();

        assertThrows(IllegalArgumentException.class, () -> goal.uncommit(bd("30.01")));
        assertEquals(bd(50), goal.getCommittedAmount());
    }

    @Test
    @DisplayName("uncommit(amount) rejects null, zero, or negative amounts")
    void uncommitRejectsNullZeroOrNegativeAmount() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .committedAmount(bd(50))
                .confirmedAmount(bd(20))
                .build();

        assertThrows(IllegalArgumentException.class, () -> goal.uncommit(null));
        assertThrows(IllegalArgumentException.class, () -> goal.uncommit(BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> goal.uncommit(bd(-1)));
        assertEquals(bd(50), goal.getCommittedAmount());
    }

    @Test
    @DisplayName("confirm(amount, isFirstOfStudent) increments confirmedAmount and contributorsCount when first")
    void confirmIncrementsConfirmedAndContributorsCountWhenFirst() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(100))
                .committedAmount(bd(50))
                .confirmedAmount(bd(10))
                .contributorsCount(1)
                .build();

        goal.confirm(bd(20), true);

        assertEquals(bd(30), goal.getConfirmedAmount());
        assertEquals(2, goal.getContributorsCount());
    }

    @Test
    @DisplayName("confirm(amount, isFirstOfStudent) increments confirmed without incrementing contributors when not first")
    void confirmIncrementsConfirmedWithoutIncrementingContributorsWhenNotFirst() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(100))
                .committedAmount(bd(50))
                .confirmedAmount(bd(10))
                .contributorsCount(1)
                .build();

        goal.confirm(bd(20), false);

        assertEquals(bd(30), goal.getConfirmedAmount());
        assertEquals(1, goal.getContributorsCount());
    }

    @Test
    @DisplayName("confirm(amount) boundary: exactly reaches committedAmount")
    void confirmBoundaryExactlyReachesCommitted() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(100))
                .committedAmount(bd(50))
                .confirmedAmount(bd(30))
                .contributorsCount(1)
                .build();

        goal.confirm(bd(20), false);

        assertEquals(bd(50), goal.getConfirmedAmount());
    }

    @Test
    @DisplayName("confirm(amount) boundary: one cent over committedAmount throws IllegalArgumentException")
    void confirmBoundaryOneCentOverCommittedThrows() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(100))
                .committedAmount(bd(50))
                .confirmedAmount(bd(30))
                .contributorsCount(1)
                .build();

        assertThrows(IllegalArgumentException.class, () -> goal.confirm(bd("20.01"), true));
        assertEquals(bd(30), goal.getConfirmedAmount());
        assertEquals(1, goal.getContributorsCount());
    }

    @Test
    @DisplayName("confirm(amount) rejects null, zero, or negative amounts")
    void confirmRejectsNullZeroOrNegativeAmount() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .committedAmount(bd(50))
                .confirmedAmount(bd(10))
                .contributorsCount(1)
                .build();

        assertThrows(IllegalArgumentException.class, () -> goal.confirm(null, true));
        assertThrows(IllegalArgumentException.class, () -> goal.confirm(BigDecimal.ZERO, true));
        assertThrows(IllegalArgumentException.class, () -> goal.confirm(bd(-5), true));
        assertEquals(bd(10), goal.getConfirmedAmount());
        assertEquals(1, goal.getContributorsCount());
    }

    @Test
    @DisplayName("unconfirm(amount, wasLastOfStudent) decrements confirmed and contributorsCount when wasLast")
    void unconfirmDecrementsConfirmedAndContributorsWhenWasLast() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(100))
                .committedAmount(bd(50))
                .confirmedAmount(bd(30))
                .contributorsCount(2)
                .build();

        goal.unconfirm(bd(10), true);

        assertEquals(bd(20), goal.getConfirmedAmount());
        assertEquals(1, goal.getContributorsCount());
    }

    @Test
    @DisplayName("unconfirm(amount, wasLastOfStudent) decrements confirmed without decrementing contributors when not last")
    void unconfirmDecrementsConfirmedWithoutDecrementingContributorsWhenNotLast() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(100))
                .committedAmount(bd(50))
                .confirmedAmount(bd(30))
                .contributorsCount(2)
                .build();

        goal.unconfirm(bd(10), false);

        assertEquals(bd(20), goal.getConfirmedAmount());
        assertEquals(2, goal.getContributorsCount());
    }

    @Test
    @DisplayName("unconfirm(amount) boundary: exactly reaches zero")
    void unconfirmBoundaryExactlyReachesZero() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .committedAmount(bd(50))
                .confirmedAmount(bd(20))
                .contributorsCount(1)
                .build();

        goal.unconfirm(bd(20), true);

        assertEquals(bd(0), goal.getConfirmedAmount());
        assertEquals(0, goal.getContributorsCount());
    }

    @Test
    @DisplayName("releaseContribution decrements confirmedAmount, committedAmount, and contributorsCount")
    void releaseContributionDecrementsBothConfirmedAndCommittedAmounts() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(100))
                .committedAmount(bd(50))
                .confirmedAmount(bd(30))
                .contributorsCount(2)
                .build();

        goal.releaseContribution(bd(15), true);

        assertEquals(bd(15), goal.getConfirmedAmount());
        assertEquals(bd(35), goal.getCommittedAmount());
        assertEquals(1, goal.getContributorsCount());
    }

    @Test
    @DisplayName("releaseContribution leaves all amounts unchanged when release is invalid")
    void releaseContributionIsAtomicWhenCommittedAmountWouldFallBelowConfirmed() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(100))
                .committedAmount(bd(20))
                .confirmedAmount(bd(30))
                .contributorsCount(2)
                .build();

        assertThrows(IllegalArgumentException.class,
                () -> goal.releaseContribution(bd(10), true));

        assertEquals(bd(30), goal.getConfirmedAmount());
        assertEquals(bd(20), goal.getCommittedAmount());
        assertEquals(2, goal.getContributorsCount());
    }

    @Test
    @DisplayName("unconfirm(amount) boundary: unconfirming below zero throws IllegalArgumentException")
    void unconfirmBoundaryBelowZeroThrows() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .committedAmount(bd(50))
                .confirmedAmount(bd(20))
                .contributorsCount(1)
                .build();

        assertThrows(IllegalArgumentException.class, () -> goal.unconfirm(bd("20.01"), false));
        assertEquals(bd(20), goal.getConfirmedAmount());
        assertEquals(1, goal.getContributorsCount());
    }

    @Test
    @DisplayName("unconfirm(amount) boundary: wasLastOfStudent when contributorsCount is 0 throws IllegalArgumentException")
    void unconfirmBoundaryWasLastWhenContributorsZeroThrows() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .committedAmount(bd(50))
                .confirmedAmount(bd(20))
                .contributorsCount(0)
                .build();

        assertThrows(IllegalArgumentException.class, () -> goal.unconfirm(bd(10), true));
        assertEquals(bd(20), goal.getConfirmedAmount());
        assertEquals(0, goal.getContributorsCount());
    }

    @Test
    @DisplayName("unconfirm(amount) rejects null, zero, or negative amounts")
    void unconfirmRejectsNullZeroOrNegativeAmount() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .committedAmount(bd(50))
                .confirmedAmount(bd(20))
                .contributorsCount(1)
                .build();

        assertThrows(IllegalArgumentException.class, () -> goal.unconfirm(null, false));
        assertThrows(IllegalArgumentException.class, () -> goal.unconfirm(BigDecimal.ZERO, false));
        assertThrows(IllegalArgumentException.class, () -> goal.unconfirm(bd(-5), false));
        assertEquals(bd(20), goal.getConfirmedAmount());
        assertEquals(1, goal.getContributorsCount());
    }

    @Test
    @DisplayName("updateAmounts accepts valid 0 <= confirmed <= committed <= target triplets")
    void updateAmountsAcceptsValidTriplets() {
        GoalEntity goal = new GoalEntity();

        goal.updateAmounts(bd(0), bd(0), bd(0));
        assertEquals(bd(0), goal.getConfirmedAmount());
        assertEquals(bd(0), goal.getCommittedAmount());
        assertEquals(bd(0), goal.getTargetAmount());

        goal.updateAmounts(bd(100), bd(250), bd(500));
        assertEquals(bd(100), goal.getConfirmedAmount());
        assertEquals(bd(250), goal.getCommittedAmount());
        assertEquals(bd(500), goal.getTargetAmount());

        goal.updateAmounts(bd(500), bd(500), bd(500));
        assertEquals(bd(500), goal.getConfirmedAmount());
        assertEquals(bd(500), goal.getCommittedAmount());
        assertEquals(bd(500), goal.getTargetAmount());
    }

    static Stream<Arguments> invalidAmountTriplets() {
        return Stream.of(
                Arguments.of(null, bd(0), bd(100)),
                Arguments.of(bd(0), null, bd(100)),
                Arguments.of(bd(0), bd(0), null),
                Arguments.of(bd(-1), bd(0), bd(100)),
                Arguments.of(bd(0), bd(-1), bd(100)),
                Arguments.of(bd(0), bd(0), bd(-1)),
                Arguments.of(bd(50), bd(40), bd(100)),
                Arguments.of(bd(10), bd(120), bd(100)),
                Arguments.of(bd(150), bd(120), bd(100))
        );
    }

    @ParameterizedTest(name = "updateAmounts({0}, {1}, {2}) throws IllegalArgumentException")
    @MethodSource("invalidAmountTriplets")
    void updateAmountsRejectsInvalidTripletsAndPreservesPriorState(
            BigDecimal confirmed, BigDecimal committed, BigDecimal target) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(20))
                .committedAmount(bd(40))
                .targetAmount(bd(100))
                .build();

        assertThrows(IllegalArgumentException.class,
                () -> goal.updateAmounts(confirmed, committed, target));

        assertEquals(bd(20), goal.getConfirmedAmount());
        assertEquals(bd(40), goal.getCommittedAmount());
        assertEquals(bd(100), goal.getTargetAmount());
    }

    @Test
    @DisplayName("setTargetAmount enforces non-negativity and >= committedAmount / confirmedAmount")
    void setTargetAmountEnforcesInvariants() {
        GoalEntity goal = new GoalEntity();
        goal.setTargetAmount(bd(200));
        assertEquals(bd(200), goal.getTargetAmount());

        goal.setCommittedAmount(bd(150));
        goal.setConfirmedAmount(bd(100));

        assertThrows(IllegalArgumentException.class, () -> goal.setTargetAmount(null));
        assertThrows(IllegalArgumentException.class, () -> goal.setTargetAmount(bd(-10)));
        assertThrows(IllegalArgumentException.class, () -> goal.setTargetAmount(bd(149)));
        assertEquals(bd(200), goal.getTargetAmount());

        GoalEntity onlyConfirmed = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(80))
                .build();
        assertThrows(IllegalArgumentException.class, () -> onlyConfirmed.setTargetAmount(bd(79)));
        onlyConfirmed.setTargetAmount(bd(80));
        assertEquals(bd(80), onlyConfirmed.getTargetAmount());
    }

    @Test
    @DisplayName("setCommittedAmount enforces confirmedAmount <= committedAmount <= targetAmount")
    void setCommittedAmountEnforcesInvariants() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(50))
                .committedAmount(bd(100))
                .targetAmount(bd(200))
                .build();

        goal.setCommittedAmount(bd(50));
        assertEquals(bd(50), goal.getCommittedAmount());

        goal.setCommittedAmount(bd(200));
        assertEquals(bd(200), goal.getCommittedAmount());

        assertThrows(IllegalArgumentException.class, () -> goal.setCommittedAmount(null));
        assertThrows(IllegalArgumentException.class, () -> goal.setCommittedAmount(bd(-1)));
        assertThrows(IllegalArgumentException.class, () -> goal.setCommittedAmount(bd(49)));
        assertThrows(IllegalArgumentException.class, () -> goal.setCommittedAmount(bd(201)));
        assertEquals(bd(200), goal.getCommittedAmount());
    }

    @Test
    @DisplayName("setConfirmedAmount enforces 0 <= confirmedAmount <= committedAmount and <= targetAmount")
    void setConfirmedAmountEnforcesInvariants() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(50))
                .committedAmount(bd(100))
                .targetAmount(bd(200))
                .build();

        goal.setConfirmedAmount(bd(0));
        assertEquals(bd(0), goal.getConfirmedAmount());

        goal.setConfirmedAmount(bd(100));
        assertEquals(bd(100), goal.getConfirmedAmount());

        assertThrows(IllegalArgumentException.class, () -> goal.setConfirmedAmount(null));
        assertThrows(IllegalArgumentException.class, () -> goal.setConfirmedAmount(bd(-5)));
        assertThrows(IllegalArgumentException.class, () -> goal.setConfirmedAmount(bd(101)));
        assertEquals(bd(100), goal.getConfirmedAmount());

        GoalEntity withoutCommitted = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(120))
                .build();
        assertThrows(IllegalArgumentException.class, () -> withoutCommitted.setConfirmedAmount(bd(121)));
        withoutCommitted.setConfirmedAmount(bd(120));
        assertEquals(bd(120), withoutCommitted.getConfirmedAmount());
    }

    @Test
    @DisplayName("setContributorsCount and optional mode setters reject negative values")
    void countersAndOptionalModeAmountSettersEnforceNonNegativity() {
        GoalEntity goal = new GoalEntity();

        goal.setContributorsCount(0);
        assertEquals(0, goal.getContributorsCount());
        goal.setContributorsCount(12);
        assertEquals(12, goal.getContributorsCount());
        assertThrows(IllegalArgumentException.class, () -> goal.setContributorsCount(null));
        assertThrows(IllegalArgumentException.class, () -> goal.setContributorsCount(-1));

        goal.setMinContribution(null);
        assertNull(goal.getMinContribution());
        goal.setMinContribution(bd(10));
        assertEquals(bd(10), goal.getMinContribution());
        assertThrows(IllegalArgumentException.class, () -> goal.setMinContribution(bd(-1)));

        goal.setMaxPerStudent(null);
        assertNull(goal.getMaxPerStudent());
        goal.setMaxPerStudent(bd(100));
        assertEquals(bd(100), goal.getMaxPerStudent());
        assertThrows(IllegalArgumentException.class, () -> goal.setMaxPerStudent(bd(-1)));

        goal.setFixedAmount(null);
        assertNull(goal.getFixedAmount());
        goal.setFixedAmount(bd(50));
        assertEquals(bd(50), goal.getFixedAmount());
        assertThrows(IllegalArgumentException.class, () -> goal.setFixedAmount(bd(-1)));
    }

    @Test
    @DisplayName("validateAmountInvariants checks all amount and counter fields")
    void validateAmountInvariantsChecksAllFields() {
        GoalEntity valid = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(50))
                .committedAmount(bd(100))
                .targetAmount(bd(200))
                .contributorsCount(2)
                .minContribution(bd(10))
                .maxPerStudent(bd(100))
                .fixedAmount(bd(50))
                .build();
        valid.validateAmountInvariants();

        GoalEntity negativeContributors = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(0))
                .committedAmount(bd(0))
                .targetAmount(bd(100))
                .contributorsCount(-1)
                .build();
        assertThrows(IllegalArgumentException.class, negativeContributors::validateAmountInvariants);

        GoalEntity negativeMin = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(0))
                .committedAmount(bd(0))
                .targetAmount(bd(100))
                .minContribution(bd(-5))
                .build();
        assertThrows(IllegalArgumentException.class, negativeMin::validateAmountInvariants);

        GoalEntity negativeMax = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(0))
                .committedAmount(bd(0))
                .targetAmount(bd(100))
                .maxPerStudent(bd(-5))
                .build();
        assertThrows(IllegalArgumentException.class, negativeMax::validateAmountInvariants);

        GoalEntity negativeFixed = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(0))
                .committedAmount(bd(0))
                .targetAmount(bd(100))
                .fixedAmount(bd(-5))
                .build();
        assertThrows(IllegalArgumentException.class, negativeFixed::validateAmountInvariants);
    }

    @Test
    @DisplayName("prePersist initializes defaults and validates amount invariants")
    void prePersistInitializesDefaultsAndValidatesInvariants() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .targetAmount(bd(500))
                .build();

        goal.prePersist();

        assertNotNull(goal.getCreatedAt());
        assertNotNull(goal.getUpdatedAt());
        assertFalse(goal.getDeleted());
        assertNotNull(goal.getGoalRef());
        assertEquals(GoalStatus.DRAFT, goal.getStatus());
        assertEquals(bd(0), goal.getCommittedAmount());
        assertEquals(bd(0), goal.getConfirmedAmount());
        assertEquals(0, goal.getContributorsCount());
        assertEquals(GoalFailurePolicy.REFUND, goal.getOnFailure());
        assertEquals(0, goal.getCreatedAt().getNano() % 1_000);
    }

    @Test
    @DisplayName("prePersist initializes publishedAt when goal is created directly as OPEN")
    void prePersistInitializesPublishedAtWhenCreatedAsOpen() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.OPEN)
                .targetAmount(bd(500))
                .build();

        assertNull(goal.getPublishedAt());
        goal.prePersist();

        assertEquals(GoalStatus.OPEN, goal.getStatus());
        assertNotNull(goal.getPublishedAt());
    }

    @Test
    @DisplayName("prePersist preserves already-initialized fields and handles null targetAmount")
    void prePersistPreservesExplicitFields() {
        LocalDateTime created = LocalDateTime.of(2026, 3, 1, 9, 30);
        LocalDateTime updated = LocalDateTime.of(2026, 3, 1, 10, 0);
        UUID ref = UUID.randomUUID();
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .createdAt(created)
                .updatedAt(updated)
                .deleted(true)
                .goalRef(ref)
                .committedAmount(bd(40))
                .confirmedAmount(bd(20))
                .contributorsCount(2)
                .onFailure(GoalFailurePolicy.FORFEIT)
                .build();

        goal.prePersist();

        assertEquals(created, goal.getCreatedAt());
        assertEquals(updated, goal.getUpdatedAt());
        assertTrue(goal.getDeleted());
        assertEquals(ref, goal.getGoalRef());
        assertEquals(bd(40), goal.getCommittedAmount());
        assertEquals(bd(20), goal.getConfirmedAmount());
        assertEquals(2, goal.getContributorsCount());
        assertEquals(GoalFailurePolicy.FORFEIT, goal.getOnFailure());
    }

    @Test
    @DisplayName("prePersist and preUpdate reject broken amount invariants when targetAmount is set")
    void lifecycleCallbacksRejectBrokenInvariants() {
        GoalEntity brokenPersist = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(150))
                .committedAmount(bd(100))
                .targetAmount(bd(200))
                .build();
        assertThrows(IllegalArgumentException.class, brokenPersist::prePersist);

        GoalEntity brokenUpdate = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .confirmedAmount(bd(50))
                .committedAmount(bd(250))
                .targetAmount(bd(200))
                .build();
        assertThrows(IllegalArgumentException.class, brokenUpdate::preUpdate);
    }

    @Test
    @DisplayName("preUpdate refreshes updatedAt and succeeds when targetAmount is null or valid")
    void preUpdateRefreshesTimestamp() {
        LocalDateTime oldUpdatedAt = LocalDateTime.of(2026, 1, 1, 0, 0);
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .updatedAt(oldUpdatedAt)
                .confirmedAmount(bd(10))
                .committedAmount(bd(20))
                .targetAmount(bd(100))
                .build();

        goal.preUpdate();
        assertTrue(goal.getUpdatedAt().isAfter(oldUpdatedAt));

        GoalEntity withoutTarget = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .updatedAt(oldUpdatedAt)
                .build();
        withoutTarget.preUpdate();
        assertTrue(withoutTarget.getUpdatedAt().isAfter(oldUpdatedAt));
    }

    @Test
    @DisplayName("bankOrderId returns goalRef string and throws when goalRef is null")
    void bankOrderIdReturnsGoalRefStringAndThrowsWhenNull() {
        UUID ref = UUID.randomUUID();
        GoalEntity withRef = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(42L)
                .goalRef(ref)
                .build();
        assertEquals(ref.toString(), withRef.bankOrderId());

        GoalEntity withoutRef = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(42L)
                .goalRef(null)
                .build();
        assertThrows(IllegalStateException.class, withoutRef::bankOrderId);
    }

    @Test
    @DisplayName("constants and @Table indexes are correctly defined")
    void constantsAndTableIndexesAreCorrectlyDefined() {
        assertEquals("idx_goal_course_status", GoalEntity.COURSE_STATUS_INDEX);
        assertEquals("idx_goal_status_closes_at", GoalEntity.STATUS_CLOSES_AT_INDEX);
        assertEquals(12, GoalEntity.PRICE_PRECISION);
        assertEquals(2, GoalEntity.PRICE_SCALE);

        Table table = GoalEntity.class.getAnnotation(Table.class);
        assertNotNull(table);
        assertEquals("goal", table.name());
        assertEquals(2, table.indexes().length);
        assertTrue(Arrays.stream(table.indexes())
                .anyMatch(idx -> idx.name().equals(GoalEntity.COURSE_STATUS_INDEX)
                        && idx.columnList().equals("organization_id, course_id, status")));
        assertTrue(Arrays.stream(table.indexes())
                .anyMatch(idx -> idx.name().equals(GoalEntity.STATUS_CLOSES_AT_INDEX)
                        && idx.columnList().equals("status, closes_at")));
    }

    @Test
    @DisplayName("builder and getters cover ITEM copy fields, EXTERNAL fields, and @Version")
    void builderAndGettersCoverItemCopyAndExternalFields() {
        UUID ref = UUID.randomUUID();
        LocalDateTime closesAt = LocalDateTime.of(2026, 6, 30, 23, 59);
        GoalEntity itemGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(10L)
                .goalRef(ref)
                .courseId("course-2026-1k1")
                .professorId("prof-77")
                .title("Prorroga colectiva TP2")
                .description("Meta colectiva para extender la entrega 48h")
                .benefitType(GoalBenefitType.ITEM)
                .sourceOfferId(5L)
                .templateId("boost-xp-2x")
                .itemType(ItemType.BOOST_XP)
                .itemName("Boost XP Colectivo")
                .itemDescription("Duplica XP obtenido")
                .itemConfiguration("{\"multiplier\":2}")
                .targetAmount(bd(1000))
                .committedAmount(bd(300))
                .confirmedAmount(bd(200))
                .contributorsCount(4)
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(bd(25))
                .maxPerStudent(bd(250))
                .onFailure(GoalFailurePolicy.REFUND)
                .closesAt(closesAt)
                .status(GoalStatus.OPEN)
                .version(1L)
                .deleted(false)
                .build();

        assertEquals(10L, itemGoal.getId());
        assertEquals(ref, itemGoal.getGoalRef());
        assertEquals("course-2026-1k1", itemGoal.getCourseId());
        assertEquals("prof-77", itemGoal.getProfessorId());
        assertEquals("Prorroga colectiva TP2", itemGoal.getTitle());
        assertEquals("Meta colectiva para extender la entrega 48h", itemGoal.getDescription());
        assertEquals(GoalBenefitType.ITEM, itemGoal.getBenefitType());
        assertEquals(5L, itemGoal.getSourceOfferId());
        assertEquals("boost-xp-2x", itemGoal.getTemplateId());
        assertEquals(ItemType.BOOST_XP, itemGoal.getItemType());
        assertEquals("Boost XP Colectivo", itemGoal.getItemName());
        assertEquals("Duplica XP obtenido", itemGoal.getItemDescription());
        assertEquals("{\"multiplier\":2}", itemGoal.getItemConfiguration());
        assertEquals(GoalContributionMode.FREE, itemGoal.getContributionMode());
        assertEquals(closesAt, itemGoal.getClosesAt());
        assertEquals(1L, itemGoal.getVersion());

        GoalEntity externalGoal = new GoalEntity();
        externalGoal.setBenefitType(GoalBenefitType.EXTERNAL);
        externalGoal.setExternalBenefitTitle("Clase de consulta extra");
        externalGoal.setExternalBenefitDescription("Sabado 10hs por Zoom");
        externalGoal.setExternalBenefitIcon("fire");
        externalGoal.setContributionMode(GoalContributionMode.FIXED);
        externalGoal.setFixedAmount(bd(50));

        assertEquals(GoalBenefitType.EXTERNAL, externalGoal.getBenefitType());
        assertEquals("Clase de consulta extra", externalGoal.getExternalBenefitTitle());
        assertEquals("Sabado 10hs por Zoom", externalGoal.getExternalBenefitDescription());
        assertEquals("fire", externalGoal.getExternalBenefitIcon());
        assertEquals(GoalContributionMode.FIXED, externalGoal.getContributionMode());
        assertEquals(bd(50), externalGoal.getFixedAmount());
        assertNull(externalGoal.getItemConfiguration());
    }

    @Test
    @DisplayName("requestClosesAtExtension sets pendingClosesAt and pendingClosesAtRequestedAt on OPEN goal")
    void requestClosesAtExtensionSetsPendingFieldsOnOpenGoal() {
        LocalDateTime closesAt = LocalDateTime.of(2026, 11, 1, 12, 0);
        LocalDateTime newClosesAt = LocalDateTime.of(2026, 11, 8, 12, 0);
        LocalDateTime now = LocalDateTime.of(2026, 10, 17, 18, 0);

        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.OPEN)
                .closesAt(closesAt)
                .build();

        goal.requestClosesAtExtension(newClosesAt, now);

        assertEquals(newClosesAt, goal.getPendingClosesAt());
        assertEquals(now, goal.getPendingClosesAtRequestedAt());
        assertEquals(now, goal.getUpdatedAt());
        assertEquals(closesAt, goal.getClosesAt());
    }

    @Test
    @DisplayName("requestClosesAtExtension validates arguments, state, and deadline ordering")
    void requestClosesAtExtensionValidatesInvariants() {
        LocalDateTime closesAt = LocalDateTime.of(2026, 11, 1, 12, 0);
        LocalDateTime newClosesAt = LocalDateTime.of(2026, 11, 8, 12, 0);
        LocalDateTime now = LocalDateTime.of(2026, 10, 17, 18, 0);

        GoalEntity openGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.OPEN)
                .closesAt(closesAt)
                .build();

        assertThrows(IllegalArgumentException.class, () -> openGoal.requestClosesAtExtension(null, now));
        assertThrows(IllegalArgumentException.class, () -> openGoal.requestClosesAtExtension(newClosesAt, null));

        GoalEntity draftGoal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.DRAFT)
                .closesAt(closesAt)
                .build();
        assertThrows(IllegalStateException.class, () -> draftGoal.requestClosesAtExtension(newClosesAt, now));

        assertThrows(IllegalArgumentException.class,
                () -> openGoal.requestClosesAtExtension(closesAt.minusDays(1), now));
        assertThrows(IllegalArgumentException.class,
                () -> openGoal.requestClosesAtExtension(closesAt, now));

        openGoal.requestClosesAtExtension(newClosesAt, now);
        assertThrows(IllegalStateException.class,
                () -> openGoal.requestClosesAtExtension(newClosesAt.plusDays(1), now));
    }

    @Test
    @DisplayName("applyPendingClosesAt promotes pending deadline to closesAt and clears pending fields")
    void applyPendingClosesAtPromotesPendingAndClears() {
        LocalDateTime closesAt = LocalDateTime.of(2026, 11, 1, 12, 0);
        LocalDateTime newClosesAt = LocalDateTime.of(2026, 11, 8, 12, 0);

        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.OPEN)
                .closesAt(closesAt)
                .pendingClosesAt(newClosesAt)
                .pendingClosesAtRequestedAt(LocalDateTime.of(2026, 10, 17, 18, 0))
                .build();

        goal.applyPendingClosesAt();

        assertEquals(newClosesAt, goal.getClosesAt());
        assertNull(goal.getPendingClosesAt());
        assertNull(goal.getPendingClosesAtRequestedAt());

        // Calling again when pendingClosesAt is null is a safe no-op
        goal.applyPendingClosesAt();
        assertEquals(newClosesAt, goal.getClosesAt());
    }

    @Test
    @DisplayName("applyPendingClosesAt on an OPEN goal resets closingSoonNotifiedAt so the notice is sent again")
    void applyPendingClosesAtResetsClosingSoonNotifiedAt() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.OPEN)
                .closesAt(LocalDateTime.of(2026, 11, 1, 12, 0))
                .pendingClosesAt(LocalDateTime.of(2026, 11, 8, 12, 0))
                .pendingClosesAtRequestedAt(LocalDateTime.of(2026, 10, 31, 18, 0))
                .closingSoonNotifiedAt(LocalDateTime.of(2026, 10, 31, 12, 0))
                .build();

        goal.applyPendingClosesAt();

        assertEquals(LocalDateTime.of(2026, 11, 8, 12, 0), goal.getClosesAt());
        assertNull(goal.getClosingSoonNotifiedAt());
    }

    @Test
    @DisplayName("discardPendingClosesAt keeps closingSoonNotifiedAt because closesAt does not move")
    void discardPendingClosesAtKeepsClosingSoonNotifiedAt() {
        LocalDateTime notifiedAt = LocalDateTime.of(2026, 10, 31, 12, 0);
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.OPEN)
                .closesAt(LocalDateTime.of(2026, 11, 1, 12, 0))
                .pendingClosesAt(LocalDateTime.of(2026, 11, 8, 12, 0))
                .closingSoonNotifiedAt(notifiedAt)
                .build();

        goal.discardPendingClosesAt();

        assertEquals(notifiedAt, goal.getClosingSoonNotifiedAt());
    }

    @Test
    @DisplayName("discardPendingClosesAt clears pending fields without modifying closesAt")
    void discardPendingClosesAtClearsPendingWithoutModifyingClosesAt() {
        LocalDateTime closesAt = LocalDateTime.of(2026, 11, 1, 12, 0);
        LocalDateTime newClosesAt = LocalDateTime.of(2026, 11, 8, 12, 0);

        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.OPEN)
                .closesAt(closesAt)
                .pendingClosesAt(newClosesAt)
                .pendingClosesAtRequestedAt(LocalDateTime.of(2026, 10, 17, 18, 0))
                .build();

        goal.discardPendingClosesAt();

        assertEquals(closesAt, goal.getClosesAt());
        assertNull(goal.getPendingClosesAt());
        assertNull(goal.getPendingClosesAtRequestedAt());
    }

    @Test
    @DisplayName("rescheduleClosesAt rejects null newClosesAt")
    void rescheduleClosesAtRejectsNull() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A).build();
        assertThrows(IllegalArgumentException.class, () -> goal.rescheduleClosesAt(null));
    }

    @Test
    @DisplayName("rescheduleClosesAt in OPEN status resets closingSoonNotifiedAt when extending deadline")
    void rescheduleClosesAtInOpenResetsNotifiedAtWhenExtending() {
        LocalDateTime originalClosesAt = LocalDateTime.of(2026, 6, 1, 12, 0);
        LocalDateTime notifiedAt = LocalDateTime.of(2026, 5, 31, 12, 0);
        LocalDateTime extendedClosesAt = LocalDateTime.of(2026, 6, 5, 12, 0);

        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.OPEN)
                .closesAt(originalClosesAt)
                .closingSoonNotifiedAt(notifiedAt)
                .build();

        goal.rescheduleClosesAt(extendedClosesAt);

        assertEquals(extendedClosesAt, goal.getClosesAt());
        assertNull(goal.getClosingSoonNotifiedAt());
    }

    @Test
    @DisplayName("rescheduleClosesAt in OPEN status preserves closingSoonNotifiedAt when shortening or keeping deadline")
    void rescheduleClosesAtInOpenPreservesNotifiedAtWhenShorteningOrSame() {
        LocalDateTime originalClosesAt = LocalDateTime.of(2026, 6, 5, 12, 0);
        LocalDateTime notifiedAt = LocalDateTime.of(2026, 6, 4, 12, 0);
        LocalDateTime shortenedClosesAt = LocalDateTime.of(2026, 6, 3, 12, 0);

        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.OPEN)
                .closesAt(originalClosesAt)
                .closingSoonNotifiedAt(notifiedAt)
                .build();

        // Shortening
        goal.rescheduleClosesAt(shortenedClosesAt);
        assertEquals(shortenedClosesAt, goal.getClosesAt());
        assertEquals(notifiedAt, goal.getClosingSoonNotifiedAt());

        // Same timestamp
        goal.rescheduleClosesAt(shortenedClosesAt);
        assertEquals(shortenedClosesAt, goal.getClosesAt());
        assertEquals(notifiedAt, goal.getClosingSoonNotifiedAt());
    }

    @Test
    @DisplayName("rescheduleClosesAt in DRAFT status sets closesAt without altering closingSoonNotifiedAt")
    void rescheduleClosesAtInDraftSetsClosesAt() {
        LocalDateTime originalClosesAt = LocalDateTime.of(2026, 6, 1, 12, 0);
        LocalDateTime newClosesAt = LocalDateTime.of(2026, 6, 10, 12, 0);

        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .status(GoalStatus.DRAFT)
                .closesAt(originalClosesAt)
                .build();

        goal.rescheduleClosesAt(newClosesAt);

        assertEquals(newClosesAt, goal.getClosesAt());
        assertNull(goal.getClosingSoonNotifiedAt());
    }
}
