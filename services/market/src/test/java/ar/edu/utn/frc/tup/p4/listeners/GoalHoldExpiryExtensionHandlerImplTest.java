package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.bank.HoldsExpiryExtendedDto;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link GoalHoldExpiryExtensionHandlerImpl} (US-9477 T02 / Task-9552).
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
@DisplayName("GoalHoldExpiryExtensionHandlerImpl unit tests")
class GoalHoldExpiryExtensionHandlerImplTest {

    private static final Long GOAL_ID = 42L;
    private static final LocalDateTime BASE_CLOSES_AT = LocalDateTime.of(2026, 11, 1, 12, 0);
    private static final LocalDateTime NEW_CLOSES_AT = LocalDateTime.of(2026, 11, 8, 12, 0);
    private static final LocalDateTime REQUESTED_AT = LocalDateTime.of(2026, 10, 17, 18, 0);

    @Mock
    private GoalRepository goalRepository;

    @Mock
    private GoalContributionRepository goalContributionRepository;

    @InjectMocks
    private GoalHoldExpiryExtensionHandlerImpl handler;

    @Test
    @DisplayName("applyExtended: successfully applies pending closes_at when goal is OPEN and has pending extension")
    void applyExtended_shouldApplyPendingClosesAt_whenGoalIsOpenAndHasPendingExtension() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(GOAL_ID)
                .status(GoalStatus.OPEN)
                .closesAt(BASE_CLOSES_AT)
                .pendingClosesAt(NEW_CLOSES_AT)
                .pendingClosesAtRequestedAt(REQUESTED_AT)
                .build();

        when(goalRepository.findByIdForUpdate(GOAL_ID)).thenReturn(Optional.of(goal));
        when(goalContributionRepository.findByGoalIdAndStatusIn(eq(GOAL_ID), anyList()))
                .thenReturn(List.of(
                        GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A).holdId("hold-1").status(GoalContributionStatus.HELD).build(),
                        GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A).holdId("hold-2").status(GoalContributionStatus.INCREASE_REQUESTED).build()
                ));

        HoldsExpiryExtendedDto result = new HoldsExpiryExtendedDto("corr-1", UUID.randomUUID().toString(),
                List.of("hold-1", "hold-2"));

        handler.applyExtended(GOAL_ID, result);

        assertThat(goal.getClosesAt()).isEqualTo(NEW_CLOSES_AT);
        assertThat(goal.getPendingClosesAt()).isNull();
        assertThat(goal.getPendingClosesAtRequestedAt()).isNull();
        verify(goalRepository).save(goal);
    }

    @Test
    @DisplayName("applyExtended: resets closing_soon_notified_at so the 24 h notice is sent again before the new close")
    void applyExtended_shouldResetClosingSoonNotifiedAt_whenExtensionIsConfirmed() {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(GOAL_ID)
                .status(GoalStatus.OPEN)
                .closesAt(BASE_CLOSES_AT)
                .pendingClosesAt(NEW_CLOSES_AT)
                .pendingClosesAtRequestedAt(REQUESTED_AT)
                .closingSoonNotifiedAt(BASE_CLOSES_AT.minusHours(20))
                .build();

        when(goalRepository.findByIdForUpdate(GOAL_ID)).thenReturn(Optional.of(goal));
        when(goalContributionRepository.findByGoalIdAndStatusIn(eq(GOAL_ID), anyList()))
                .thenReturn(List.of(
                        GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A).holdId("hold-1").status(GoalContributionStatus.HELD).build()
                ));

        handler.applyExtended(GOAL_ID, new HoldsExpiryExtendedDto("corr-1", UUID.randomUUID().toString(),
                List.of("hold-1")));

        assertThat(goal.getClosesAt()).isEqualTo(NEW_CLOSES_AT);
        assertThat(goal.getClosingSoonNotifiedAt()).isNull();
        verify(goalRepository).save(goal);
    }

    @Test
    @DisplayName("applyExtended: applies closes_at and logs WARN when expected holds are missing from response")
    void applyExtended_shouldLogWarnAndApplyClosesAt_whenExpectedHoldsAreMissing(CapturedOutput output) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(GOAL_ID)
                .status(GoalStatus.OPEN)
                .closesAt(BASE_CLOSES_AT)
                .pendingClosesAt(NEW_CLOSES_AT)
                .pendingClosesAtRequestedAt(REQUESTED_AT)
                .build();

        when(goalRepository.findByIdForUpdate(GOAL_ID)).thenReturn(Optional.of(goal));
        when(goalContributionRepository.findByGoalIdAndStatusIn(eq(GOAL_ID), anyList()))
                .thenReturn(List.of(
                        GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A).holdId("hold-1").status(GoalContributionStatus.HELD).build(),
                        GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A).holdId("hold-missing").status(GoalContributionStatus.HELD).build()
                ));

        HoldsExpiryExtendedDto result = new HoldsExpiryExtendedDto("corr-1", UUID.randomUUID().toString(),
                List.of("hold-1"));

        handler.applyExtended(GOAL_ID, result);

        assertThat(goal.getClosesAt()).isEqualTo(NEW_CLOSES_AT);
        assertThat(goal.getPendingClosesAt()).isNull();
        verify(goalRepository).save(goal);
        assertThat(output.getAll()).contains("HOLDS_EXPIRY_EXTENDED missing expected holds for goalId=42: missingHoldIds=[hold-missing]");
    }

    @Test
    @DisplayName("applyExtended: no-op and logs WARN when goal has no pending extension (duplicate or late)")
    void applyExtended_shouldNoOpAndLogWarn_whenNoPendingExtensionExists(CapturedOutput output) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(GOAL_ID)
                .status(GoalStatus.OPEN)
                .closesAt(BASE_CLOSES_AT)
                .pendingClosesAt(null)
                .build();

        when(goalRepository.findByIdForUpdate(GOAL_ID)).thenReturn(Optional.of(goal));

        HoldsExpiryExtendedDto result = new HoldsExpiryExtendedDto("corr-1", UUID.randomUUID().toString(),
                List.of("hold-1"));

        handler.applyExtended(GOAL_ID, result);

        assertThat(goal.getClosesAt()).isEqualTo(BASE_CLOSES_AT);
        verify(goalRepository, never()).save(any());
        assertThat(output.getAll()).contains("Duplicate or late HOLDS_EXPIRY_EXTENDED received with no pending extension: goalId=42");
    }

    @Test
    @DisplayName("applyExtended: clears pending extension, logs WARN and does not update closes_at when goal is not OPEN")
    void applyExtended_shouldClearPendingAndNoOp_whenGoalIsNotOpen(CapturedOutput output) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(GOAL_ID)
                .status(GoalStatus.FAILED)
                .closesAt(BASE_CLOSES_AT)
                .pendingClosesAt(NEW_CLOSES_AT)
                .pendingClosesAtRequestedAt(REQUESTED_AT)
                .build();

        when(goalRepository.findByIdForUpdate(GOAL_ID)).thenReturn(Optional.of(goal));

        HoldsExpiryExtendedDto result = new HoldsExpiryExtendedDto("corr-1", UUID.randomUUID().toString(),
                List.of("hold-1"));

        handler.applyExtended(GOAL_ID, result);

        assertThat(goal.getClosesAt()).isEqualTo(BASE_CLOSES_AT);
        assertThat(goal.getPendingClosesAt()).isNull();
        verify(goalRepository).save(goal);
        assertThat(output.getAll()).contains("Goal holds expiry extended received for non-OPEN goal (status: FAILED): goalId=42, clearing pending extension");
    }

    @Test
    @DisplayName("applyExtended: logs WARN and returns when goal is not found")
    void applyExtended_shouldLogWarn_whenGoalNotFound(CapturedOutput output) {
        when(goalRepository.findByIdForUpdate(GOAL_ID)).thenReturn(Optional.empty());

        HoldsExpiryExtendedDto result = new HoldsExpiryExtendedDto("corr-1", UUID.randomUUID().toString(),
                List.of("hold-1"));

        handler.applyExtended(GOAL_ID, result);

        verify(goalRepository, never()).save(any());
        assertThat(output.getAll()).contains("Goal holds expiry extended for nonexistent goal: goalId=42");
    }

    @Test
    @DisplayName("applyRejected: discards pending extension and preserves original closes_at")
    void applyRejected_shouldDiscardPendingExtension_whenGoalIsOpen(CapturedOutput output) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(GOAL_ID)
                .status(GoalStatus.OPEN)
                .closesAt(BASE_CLOSES_AT)
                .pendingClosesAt(NEW_CLOSES_AT)
                .pendingClosesAtRequestedAt(REQUESTED_AT)
                .build();

        when(goalRepository.findByIdForUpdate(GOAL_ID)).thenReturn(Optional.of(goal));

        handler.applyRejected(GOAL_ID, "INVALID_TTL");

        assertThat(goal.getClosesAt()).isEqualTo(BASE_CLOSES_AT);
        assertThat(goal.getPendingClosesAt()).isNull();
        assertThat(goal.getPendingClosesAtRequestedAt()).isNull();
        verify(goalRepository).save(goal);
        assertThat(output.getAll()).contains("Goal holds expiry extension rejected by Accounting: goalId=42, reason=INVALID_TTL");
    }

    @Test
    @DisplayName("applyRejected: clears pending extension, logs WARN and does not update closes_at when goal is not OPEN")
    void applyRejected_shouldClearPendingAndLogWarn_whenGoalIsNotOpen(CapturedOutput output) {
        GoalEntity goal = GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(GOAL_ID)
                .status(GoalStatus.CANCELLED)
                .closesAt(BASE_CLOSES_AT)
                .pendingClosesAt(NEW_CLOSES_AT)
                .pendingClosesAtRequestedAt(REQUESTED_AT)
                .build();

        when(goalRepository.findByIdForUpdate(GOAL_ID)).thenReturn(Optional.of(goal));

        handler.applyRejected(GOAL_ID, "MALFORMED_COMMAND");

        assertThat(goal.getClosesAt()).isEqualTo(BASE_CLOSES_AT);
        assertThat(goal.getPendingClosesAt()).isNull();
        verify(goalRepository).save(goal);
        assertThat(output.getAll()).contains("Goal holds expiry extension rejected for non-OPEN goal (status: CANCELLED): goalId=42, clearing pending extension");
    }

    @Test
    @DisplayName("applyRejected: logs WARN and returns when goal is not found")
    void applyRejected_shouldLogWarn_whenGoalNotFound(CapturedOutput output) {
        when(goalRepository.findByIdForUpdate(GOAL_ID)).thenReturn(Optional.empty());

        handler.applyRejected(GOAL_ID, "INVALID_TTL");

        verify(goalRepository, never()).save(any());
        assertThat(output.getAll()).contains("Goal holds expiry extension rejected for nonexistent goal: goalId=42, reason=INVALID_TTL");
    }
}
