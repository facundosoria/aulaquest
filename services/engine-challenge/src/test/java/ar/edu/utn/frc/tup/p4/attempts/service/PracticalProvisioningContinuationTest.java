package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.integration.AsyncProvisioningProperties;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptOpeningOperations;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptProvisioningContext;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalProvisioningProperties;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationException;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationRejectedException;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReconciliationRequiredException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ChallengeReservationClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.PracticalWorkspaceStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptAbortResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/**
 * Behavioral tests for the asynchronous practical continuation: preparation is side-effect free,
 * activation needs READY plus the opt-in capability and (when required) a live desktop session,
 * and a lost ACK is reconciled before any abort.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount", "PMD.GodClass"})
class PracticalProvisioningContinuationTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-10-26T18:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);
    private static final LocalDateTime NOW = LocalDateTime.now(FIXED_CLOCK);

    private PracticalProvisioningTransactions checkpoints;
    private AttemptOpeningTransactions opening;
    private AttemptOpeningOperations operations;
    private AttemptExceptionalClosure closure;
    private AsyncProvisioningProperties properties;
    private PracticalProvisioningProperties workspaceProperties;
    private PracticalProvisioningContinuation continuation;

    @BeforeEach
    void setUp() {
        checkpoints = mock(PracticalProvisioningTransactions.class);
        opening = mock(AttemptOpeningTransactions.class);
        operations = mock(AttemptOpeningOperations.class);
        closure = mock(AttemptExceptionalClosure.class);
        properties = new AsyncProvisioningProperties(true, 2500L, 2500L, Duration.ofMinutes(15), 5);
        workspaceProperties = new PracticalProvisioningProperties(3, 500L, 24L);
        when(opening.freezeTutor(any(), anyBoolean())).thenAnswer(invocation -> invocation.getArgument(1));
        when(opening.provisioningTerms(any())).thenReturn(new AttemptOpeningTransactions.ProvisioningTerms(
                FIXED_INSTANT.plus(Duration.ofHours(24)), false,
                new ItemReservationPolicy(false, List.of(), 0), null, false, false, GradingMode.AUTOMATIC));
        when(opening.activationExpiresAt(any(), any())).thenReturn(NOW.plusMinutes(30));
        when(closure.closeProvisioningAsCancelled(any(), any())).thenReturn(true);
        when(checkpoints.rejectReservation(any(), any(), anyBoolean(), any())).thenAnswer(invocation -> {
            AttemptEntity current = checkpoints.find(invocation.getArgument(0));
            current.setReleaseKey(invocation.getArgument(3));
            current.setReleaseRequestedAt(NOW);
            if (invocation.getArgument(2, Boolean.class)) {
                current.setReleaseReconciliationRequired(true);
            } else {
                current.setPracticalAbortRequestedAt(NOW);
                current.setPracticalAbortReason("ACTIVATION_REFUSED");
            }
            return current;
        });
        when(checkpoints.beginRelease(any(), any())).thenAnswer(invocation -> {
            AttemptEntity current = checkpoints.find(invocation.getArgument(0));
            current.setReleaseKey(invocation.getArgument(1));
            current.setReleaseRequestedAt(NOW);
            return current;
        });
        when(checkpoints.confirmRelease(any(), any(), any())).thenAnswer(invocation -> {
            AttemptEntity current = checkpoints.find(invocation.getArgument(0));
            current.setReleaseConfirmedAt(NOW);
            current.setReservationRequestedAt(null);
            current.setReservationConfirmedAt(null);
            return current;
        });
        when(operations.releasePractical(any(), anyInt(), any()))
                .thenReturn(new ChallengeReservationClient.ReservationRelease(null, 1, false));
        continuation = new PracticalProvisioningContinuation(
                checkpoints, opening, operations, closure, properties, workspaceProperties, FIXED_CLOCK);
    }

    @Test
    @DisplayName("Returns immediately when attempt is not pending async opening")
    void returnsImmediatelyWhenAttemptNotPending() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity started = attempt(attemptId, AttemptStatus.STARTED, true, NOW.minusMinutes(30));
        when(checkpoints.find(attemptId)).thenReturn(started);

        assertThat(continuation.reconcile(attemptId)).isSameAs(started);
        verify(operations, never()).provisionPracticalAsync(any());
        verify(operations, never()).reserve(any(), any(), any());
    }

    @Test
    @DisplayName("Preparation timeout aborts without any Accounting call")
    void preparationTimeoutAbortsWithoutReservation() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(30));
        AttemptEntity closed = attempt(attemptId, AttemptStatus.FAILED, false, NOW.minusMinutes(30));
        when(checkpoints.find(attemptId)).thenReturn(pending, closed);

        continuation.reconcile(attemptId);

        verify(closure).closeProvisioningAsCancelled(eq(attemptId), eq("PREPARATION_TIMEOUT"));
        verify(operations, never()).reserve(any(), any(), any());
        verify(checkpoints).markAbortRequested(attemptId, "PREPARATION_TIMEOUT");
        verify(operations).abortPractical(any(), any(), eq("PREPARATION_TIMEOUT"), eq("PREPARATION_TIMEOUT"));
        verify(checkpoints).confirmAbort(attemptId);
    }

    @Test
    @DisplayName("READY never activates without the explicit opt-in and known desktop truth")
    void readyWithoutKnownCapabilityStaysPending() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(1));
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(checkpoints.acknowledgeProvisioning(attemptId)).thenReturn(pending);
        when(checkpoints.recordWorkspaceReady(attemptId)).thenReturn(pending);
        when(operations.practicalProvisioningStatus(any())).thenReturn(
                ready(true, null, null, null, null));

        continuation.reconcile(attemptId);

        verify(operations, never()).reserve(any(), any(), any());
        verify(operations, never()).activatePractical(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("READY with the opt-in but no live desktop stays pending")
    void readyWithoutDesktopStaysPending() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(1));
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(checkpoints.acknowledgeProvisioning(attemptId)).thenReturn(pending);
        when(checkpoints.recordWorkspaceReady(attemptId)).thenReturn(pending);
        when(operations.practicalProvisioningStatus(any())).thenReturn(
                ready(true, true, true, false, null));

        continuation.reconcile(attemptId);

        verify(operations, never()).reserve(any(), any(), any());
        verify(operations, never()).activatePractical(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("READY plus live desktop reserves once and applies the authoritative pair once")
    void readyWithLiveDesktopActivatesOnce() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(1));
        AttemptEntity active = attempt(attemptId, AttemptStatus.STARTED, true, NOW.minusMinutes(2));
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(checkpoints.acknowledgeProvisioning(attemptId)).thenReturn(pending);
        when(checkpoints.recordWorkspaceReady(attemptId)).thenReturn(pending);
        when(checkpoints.beginReservation(attemptId, true)).thenReturn(pending);
        when(checkpoints.confirmReservation(eq(attemptId), any(), any(), any())).thenAnswer(invocation -> {
            pending.setReservationConfirmedAt(NOW);
            return pending;
        });
        when(checkpoints.saveActivationIntent(eq(attemptId), any(), any(), any())).thenAnswer(invocation -> {
            pending.setActivationKey(invocation.getArgument(1, UUID.class));
            pending.setActivationStartedAt(invocation.getArgument(2, LocalDateTime.class));
            pending.setActivationDeadline(invocation.getArgument(3, LocalDateTime.class));
            return pending;
        });
        when(operations.practicalProvisioningStatus(any())).thenReturn(
                ready(true, true, true, true, "session-1"));
        when(operations.reserve(any())).thenReturn(new ReservationOutcome(null, List.of()));
        when(operations.activatePractical(any(), any(), any(), any(), eq("session-1"))).thenAnswer(invocation ->
                new PracticalAttemptActivationResponse(attemptId, "ACTIVATED", invocation.getArgument(2, Instant.class), FIXED_INSTANT,
                        invocation.getArgument(3, Instant.class), true, false, invocation.getArgument(1, UUID.class), "session-1"));
        when(opening.confirmAsyncActivation(eq(attemptId), any())).thenReturn(active);

        AttemptEntity result = continuation.reconcile(pending.getId());

        assertThat(result.getStatus()).isEqualTo(AttemptStatus.STARTED);
        verify(operations).reserve(any());
        verify(operations, never()).releasePractical(any(), anyInt(), any());
        verify(operations).activatePractical(any(), any(), any(), any(), eq("session-1"));
        verify(opening).confirmAsyncActivation(eq(attemptId), any());
    }

    @Test
    @DisplayName("Inline READY starts locally without the remote activation command")
    void inlineReadyStartsLocallyWithoutDesktop() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(1));
        AttemptEntity active = attempt(attemptId, AttemptStatus.STARTED, true, NOW.minusMinutes(2));
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(checkpoints.acknowledgeProvisioning(attemptId)).thenReturn(pending);
        when(checkpoints.recordWorkspaceReady(attemptId)).thenReturn(pending);
        when(checkpoints.beginReservation(eq(attemptId), anyBoolean())).thenAnswer(invocation -> {
            releaseRoundIfConfirmed(pending);
            if (pending.getReservationGeneration() == null) {
                pending.setReservationGeneration(1);
            }
            return pending;
        });
        when(checkpoints.confirmReservation(eq(attemptId), any(), any(), any())).thenAnswer(invocation -> {
            pending.setReservationConfirmedAt(NOW);
            return pending;
        });
        when(checkpoints.saveActivationIntent(eq(attemptId), any(), any(), any())).thenAnswer(invocation -> {
            pending.setActivationKey(invocation.getArgument(1, UUID.class));
            pending.setActivationStartedAt(invocation.getArgument(2, LocalDateTime.class));
            pending.setActivationDeadline(invocation.getArgument(3, LocalDateTime.class));
            return pending;
        });
        when(operations.practicalProvisioningStatus(any())).thenReturn(ready(false, true, false, null, null));
        when(operations.reserve(any(), any(), any())).thenReturn(new ReservationOutcome(null, List.of()));
        when(opening.confirmAsyncActivation(eq(attemptId), any())).thenReturn(active);

        assertThat(continuation.reconcile(pending.getId()).getStatus()).isEqualTo(AttemptStatus.STARTED);
        verify(operations, never()).activatePractical(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("A preparation timeout no longer applies after READY")
    void readyStopsThePreparationTimeout() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(30));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(29));
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(checkpoints.acknowledgeProvisioning(attemptId)).thenReturn(pending);
        when(checkpoints.recordWorkspaceReady(attemptId)).thenAnswer(invocation -> {
            pending.setWorkspaceReadyAt(NOW);
            return pending;
        });
        when(operations.practicalProvisioningStatus(any())).thenReturn(ready(true, true, true, false, null));

        continuation.reconcile(attemptId);

        verify(closure, never()).closeProvisioningAsCancelled(any(), any());
    }

    @Test
    @DisplayName("A peer technical abort closes once without sending the abort back")
    void peerAbortClosesTechnically() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(1));
        AttemptEntity closed = attempt(attemptId, AttemptStatus.FAILED, false, NOW.minusMinutes(2));
        when(checkpoints.find(attemptId)).thenReturn(pending, pending, closed);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(operations.practicalProvisioningStatus(any())).thenReturn(aborted("PREPARATION_TIMEOUT"));

        continuation.reconcile(attemptId);

        verify(checkpoints).markAbortRequested(attemptId, "PREPARATION_TIMEOUT");
        verify(checkpoints).confirmAbort(attemptId);
        verify(closure).closeProvisioningAsCancelled(eq(attemptId), any());
        verify(operations, never()).abortPractical(any(), any(), any(), any());
        verify(operations, never()).reserve(any(), any(), any());
    }

    @Test
    @DisplayName("A Practical-owned desktop wait abort is finalized locally, never echoed to Tema 05")
    void peerDesktopWaitAbortIsNeverEchoed() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(1));
        AttemptEntity closed = attempt(attemptId, AttemptStatus.FAILED, false, NOW.minusMinutes(2));
        when(checkpoints.find(attemptId)).thenReturn(pending, pending, closed);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(operations.practicalProvisioningStatus(any())).thenReturn(aborted("DESKTOP_WAIT_LIFETIME_EXPIRED"));

        continuation.reconcile(attemptId);

        verify(checkpoints).markAbortRequested(attemptId, "DESKTOP_WAIT_LIFETIME_EXPIRED");
        verify(checkpoints).confirmAbort(attemptId);
        verify(closure).closeProvisioningAsCancelled(eq(attemptId),
                eq("Tema 05 aborted the practical preparation (DESKTOP_WAIT_LIFETIME_EXPIRED)"));
        verify(operations, never()).abortPractical(any(), any(), any(), any());
    }

    @Test
    @DisplayName("An abort owed to Practical under its own reason is confirmed locally, never sent")
    void desktopWaitAbortIsConfirmedInsteadOfBeingSent() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setPracticalAbortRequestedAt(NOW.minusSeconds(30));
        pending.setPracticalAbortReason("DESKTOP_WAIT_LIFETIME_EXPIRED");
        when(checkpoints.find(attemptId)).thenReturn(pending);

        continuation.reconcile(attemptId);

        verify(operations, never()).abortPractical(any(), any(), any(), any());
        verify(operations, never()).practicalProvisioningStatus(any());
        verify(checkpoints).confirmAbort(attemptId);
        verify(closure).closeProvisioningAsCancelled(eq(attemptId), any());
    }

    @Test
    @DisplayName("A desktop-wait abort of a lost activation waits for the peer instead of closing")
    void desktopWaitAbortOfLostActivationWaitsForThePeer() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(30));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(29));
        pending.setActivationStartedAt(NOW.minusMinutes(25));
        pending.setReservationConfirmedAt(NOW.minusMinutes(26));
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(operations.practicalProvisioningStatus(any()))
                .thenReturn(readyWith(true, true, true, true, null, FIXED_INSTANT.minusSeconds(60)));

        continuation.reconcile(attemptId);

        // The activation answer was lost: Practical may still apply it, so Motor neither sends a
        // command it refuses nor confirms an abort that would cancel and refund a live data plane.
        verify(operations, never()).abortPractical(any(), any(), any(), any());
        verify(checkpoints, never()).confirmAbort(attemptId);
        verify(closure, never()).closeProvisioningAsCancelled(any(), any());
    }

    @Test
    @DisplayName("A refused abort of an attempt the peer already aborted is confirmed instead of retried")
    void refusedAbortOfPeerAbortedAttemptIsConfirmed() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setPracticalAbortRequestedAt(NOW.minusSeconds(30));
        pending.setPracticalAbortReason("PREPARATION_TIMEOUT");
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(operations.abortPractical(any(), any(), any(), any())).thenThrow(
                new PracticalAttemptProvisioningException("PRACTICAL_ABORT_UNAVAILABLE",
                        HttpStatus.SERVICE_UNAVAILABLE, "reason must be one of [...]"));
        when(operations.practicalProvisioningStatus(any())).thenReturn(aborted("PREPARATION_TIMEOUT"));

        continuation.reconcile(attemptId);

        // A sendable reason is still sent: only the refusal path decides to confirm.
        verify(operations).abortPractical(any(), any(), any(), any());
        verify(checkpoints).confirmAbort(attemptId);
        verify(closure).closeProvisioningAsCancelled(eq(attemptId), any());
    }

    @Test
    @DisplayName("A pending desktop-wait abort owed by the sweep is confirmed without being resent")
    void pendingDesktopWaitAbortIsConfirmedWithoutBeingResent() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.FAILED, false, NOW.minusMinutes(2));
        pending.setPracticalAbortRequestedAt(NOW.minusSeconds(30));
        pending.setPracticalAbortReason("DESKTOP_WAIT_LIFETIME_EXPIRED");
        when(checkpoints.find(attemptId)).thenReturn(pending);

        continuation.retryAbort(attemptId);

        verify(operations, never()).abortPractical(any(), any(), any(), any());
        verify(checkpoints).confirmAbort(attemptId);
    }

    @Test
    @DisplayName("A remote activation with the persisted key is reconciled before a timeout abort")
    void remoteActivationIsReconciledBeforeTimeout() {
        UUID attemptId = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(30));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(29));
        pending.setActivationKey(key);
        pending.setActivationStartedAt(NOW.minusMinutes(25));
        pending.setActivationDeadline(NOW.minusMinutes(5));
        pending.setReservationConfirmedAt(NOW.minusMinutes(26));
        AttemptEntity active = attempt(attemptId, AttemptStatus.STARTED, true, NOW.minusMinutes(25));
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(operations.practicalProvisioningStatus(any())).thenReturn(activated(key, NOW.minusMinutes(25)));
        when(opening.confirmAsyncActivation(attemptId, key)).thenReturn(active);

        continuation.reconcile(attemptId);

        verify(opening).confirmAsyncActivation(attemptId, key);
        verify(closure, never()).closeProvisioningAsCancelled(any(), any());
        verify(operations, never()).abortPractical(any(), any(), any(), any());
    }

    @Test
    @DisplayName("A lost activation ACK is recovered from the remote state without activating again")
    void lostAckRecoversWithoutSecondActivation() {
        UUID attemptId = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setActivationKey(key);
        pending.setActivationStartedAt(NOW.minusMinutes(1));
        pending.setActivationDeadline(NOW.plusMinutes(29));
        pending.setReservationConfirmedAt(NOW.minusMinutes(1));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(2));
        AttemptEntity active = attempt(attemptId, AttemptStatus.STARTED, true, NOW.minusMinutes(1));
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(operations.practicalProvisioningStatus(any())).thenReturn(activated(key, NOW.minusMinutes(1)));
        when(opening.confirmAsyncActivation(attemptId, key)).thenReturn(active);

        continuation.reconcile(attemptId);

        verify(opening).confirmAsyncActivation(attemptId, key);
        verify(operations, never()).activatePractical(any(), any(), any(), any(), any());
        verify(closure, never()).closeProvisioningAsCancelled(any(), any());
    }

    @Test
    @DisplayName("A transient activation answer keeps the pending identity")
    void transientActivationKeepsPending() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(1));
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(checkpoints.acknowledgeProvisioning(attemptId)).thenReturn(pending);
        when(checkpoints.recordWorkspaceReady(attemptId)).thenReturn(pending);
        when(checkpoints.beginReservation(eq(attemptId), anyBoolean())).thenAnswer(invocation -> {
            releaseRoundIfConfirmed(pending);
            if (pending.getReservationGeneration() == null) {
                pending.setReservationGeneration(1);
            }
            return pending;
        });
        when(checkpoints.confirmReservation(eq(attemptId), any(), any(), any())).thenAnswer(invocation -> {
            pending.setReservationConfirmedAt(NOW);
            return pending;
        });
        when(checkpoints.saveActivationIntent(eq(attemptId), any(), any(), any())).thenAnswer(invocation -> {
            pending.setActivationKey(invocation.getArgument(1, UUID.class));
            pending.setActivationStartedAt(invocation.getArgument(2, LocalDateTime.class));
            pending.setActivationDeadline(invocation.getArgument(3, LocalDateTime.class));
            return pending;
        });
        when(operations.practicalProvisioningStatus(any())).thenReturn(ready(true, true, true, true, "s-1"));
        when(operations.reserve(any(), any(), any())).thenReturn(new ReservationOutcome(null, List.of()));
        when(operations.activatePractical(any(), any(), any(), any(), any())).thenThrow(
                new PracticalAttemptProvisioningException("PRACTICAL_ACTIVATION_PENDING",
                        HttpStatus.SERVICE_UNAVAILABLE, "not ready"));
        when(checkpoints.clearActivationIntent(eq(attemptId), any())).thenReturn(pending);

        assertThat(continuation.reconcile(pending.getId()).getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        verify(closure, never()).closeProvisioningAsCancelled(any(), any());
    }

    @Test
    @DisplayName("A definitive activation deadline rejection aborts technically")
    void activationDeadlineRejectionAborts() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(1));
        AttemptEntity closed = attempt(attemptId, AttemptStatus.FAILED, false, NOW.minusMinutes(2));
        when(checkpoints.find(attemptId)).thenReturn(pending, closed);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(checkpoints.acknowledgeProvisioning(attemptId)).thenReturn(pending);
        when(checkpoints.recordWorkspaceReady(attemptId)).thenReturn(pending);
        when(checkpoints.beginReservation(eq(attemptId), anyBoolean())).thenAnswer(invocation -> {
            releaseRoundIfConfirmed(pending);
            if (pending.getReservationGeneration() == null) {
                pending.setReservationGeneration(1);
            }
            return pending;
        });
        when(checkpoints.confirmReservation(eq(attemptId), any(), any(), any())).thenAnswer(invocation -> {
            pending.setReservationConfirmedAt(NOW);
            return pending;
        });
        when(checkpoints.saveActivationIntent(eq(attemptId), any(), any(), any())).thenAnswer(invocation -> {
            pending.setActivationKey(invocation.getArgument(1, UUID.class));
            pending.setActivationStartedAt(invocation.getArgument(2, LocalDateTime.class));
            pending.setActivationDeadline(invocation.getArgument(3, LocalDateTime.class));
            return pending;
        });
        when(operations.practicalProvisioningStatus(any())).thenReturn(ready(true, true, true, true, "s-1"));
        when(operations.reserve(any(), any(), any())).thenReturn(new ReservationOutcome(null, List.of()));
        when(operations.activatePractical(any(), any(), any(), any(), any())).thenThrow(
                new PracticalAttemptProvisioningException("PRACTICAL_ACTIVATION_DEADLINE_PASSED",
                        HttpStatus.CONFLICT, "deadline passed", null, true));

        continuation.reconcile(attemptId);

        verify(closure).closeProvisioningAsCancelled(eq(attemptId), any());
        verify(checkpoints).markAbortRequested(attemptId, "ABSOLUTE_DEADLINE_BEFORE_ACTIVATION");
    }

    @Test
    @DisplayName("A definitive reservation rejection aborts and clears the reservation intent")
    void reservationRejectionAborts() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(1));
        AttemptEntity closed = attempt(attemptId, AttemptStatus.FAILED, false, NOW.minusMinutes(2));
        when(checkpoints.find(attemptId)).thenReturn(pending, closed);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(checkpoints.acknowledgeProvisioning(attemptId)).thenReturn(pending);
        when(checkpoints.recordWorkspaceReady(attemptId)).thenReturn(pending);
        when(checkpoints.beginReservation(eq(attemptId), anyBoolean())).thenAnswer(invocation -> {
            releaseRoundIfConfirmed(pending);
            if (pending.getReservationGeneration() == null) {
                pending.setReservationGeneration(1);
            }
            return pending;
        });
        when(operations.practicalProvisioningStatus(any())).thenReturn(ready(true, true, true, true, "s-1"));
        when(operations.reserve(any(), any(), any())).thenThrow(
                new AccountingReservationRejectedException("INSUFFICIENT_LIVES", null));

        assertThatThrownBy(() -> continuation.reconcile(pending.getId()))
                .isInstanceOf(AccountingReservationRejectedException.class);
        verify(checkpoints).rejectReservation(eq(attemptId), eq(1), eq(false), any());
        verify(closure).closeProvisioningAsCancelled(eq(attemptId), any());
        verify(checkpoints).markAbortRequested(attemptId, "ACTIVATION_REFUSED");
    }

    @Test
    @DisplayName("A definitively rejected activation intent does not charge the preactivation wait")
    void rejectedActivationIntentRenewsTheStartBoundary() {
        MutableClock mutable = new MutableClock(FIXED_INSTANT);
        PracticalProvisioningContinuation timed = new PracticalProvisioningContinuation(
                checkpoints, opening, operations, closure, properties, workspaceProperties, mutable);
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false,
                LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC).minusMinutes(2));
        pending.setProvisioningRequestedAt(LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC).minusMinutes(1));
        AttemptEntity active = attempt(attemptId, AttemptStatus.STARTED, true,
                LocalDateTime.ofInstant(FIXED_INSTANT, ZoneOffset.UTC).minusMinutes(2));
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(checkpoints.acknowledgeProvisioning(attemptId)).thenReturn(pending);
        when(checkpoints.recordWorkspaceReady(attemptId)).thenReturn(pending);
        when(checkpoints.beginReservation(eq(attemptId), anyBoolean())).thenAnswer(invocation -> {
            releaseRoundIfConfirmed(pending);
            if (pending.getReservationGeneration() == null) {
                pending.setReservationGeneration(1);
            }
            return pending;
        });
        when(checkpoints.confirmReservation(eq(attemptId), any(), any(), any())).thenAnswer(invocation -> {
            pending.setReservationConfirmedAt(NOW);
            return pending;
        });
        java.util.List<LocalDateTime> starts = new java.util.ArrayList<>();
        java.util.List<UUID> keys = new java.util.ArrayList<>();
        when(checkpoints.saveActivationIntent(eq(attemptId), any(), any(), any())).thenAnswer(invocation -> {
            UUID key = invocation.getArgument(1, UUID.class);
            LocalDateTime startedAt = invocation.getArgument(2, LocalDateTime.class);
            keys.add(key);
            starts.add(startedAt);
            pending.setActivationKey(key);
            pending.setActivationStartedAt(startedAt);
            pending.setActivationDeadline(invocation.getArgument(3, LocalDateTime.class));
            return pending;
        });
        doAnswer(invocation -> {
            pending.setActivationKey(null);
            pending.setActivationStartedAt(null);
            pending.setActivationDeadline(null);
            return pending;
        }).when(checkpoints).clearActivationIntent(eq(attemptId), any());
        when(operations.practicalProvisioningStatus(any())).thenReturn(ready(true, true, true, true, "s-1"));
        when(operations.reserve(any(), any(), any())).thenReturn(new ReservationOutcome(null, List.of()));
        when(opening.activationExpiresAt(any(), any())).thenAnswer(invocation ->
                invocation.getArgument(1, LocalDateTime.class).plusMinutes(30));
        doThrow(new PracticalAttemptProvisioningException("PRACTICAL_ACTIVATION_PENDING",
                HttpStatus.SERVICE_UNAVAILABLE, "desktop went away"))
                .when(operations).activatePractical(any(), any(), any(), any(), any());

        assertThat(timed.reconcile(pending.getId()).getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(starts).hasSize(1);
        UUID firstKey = keys.getFirst();
        LocalDateTime firstStart = starts.getFirst();

        mutable.advance(Duration.ofMinutes(5));
        doAnswer(invocation -> new PracticalAttemptActivationResponse(attemptId, "ACTIVATED",
                invocation.getArgument(2, Instant.class), mutable.instant(),
                invocation.getArgument(3, Instant.class), true, false,
                invocation.getArgument(1, UUID.class), invocation.getArgument(4, String.class)))
                .when(operations).activatePractical(any(), any(), any(), any(), any());
        when(opening.confirmAsyncActivation(eq(attemptId), any())).thenReturn(active);

        assertThat(timed.reconcile(pending.getId()).getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(starts).hasSize(2);
        assertThat(keys.get(1)).isNotEqualTo(firstKey);
        assertThat(starts.get(1)).isAfter(firstStart);
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant initial) {
            instant = initial;
        }

        private void advance(Duration amount) {
            instant = instant.plus(amount);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }

    private PracticalWorkspaceStatus ready(boolean activationRequired, Boolean supported,
            Boolean desktopRequired, Boolean desktopConnected, String sessionId) {
        return readyWith(activationRequired, supported, desktopRequired, desktopConnected, sessionId, null);
    }

    @Test
    @DisplayName("An unknown activation_required never starts and stays bounded by the deadline")
    void unknownActivationRequiredFailsClosed() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(1));
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(checkpoints.acknowledgeProvisioning(attemptId)).thenReturn(pending);
        when(checkpoints.recordWorkspaceReady(attemptId)).thenReturn(pending);
        when(operations.practicalProvisioningStatus(any())).thenReturn(
                readyWith(null, true, false, null, null, null));

        continuation.reconcile(attemptId);

        assertThat(pending.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        verify(operations, never()).reserve(any(), any(), any());
        verify(operations, never()).activatePractical(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("A missing capability field still expires at the technical deadline instead of waiting forever")
    void missingCapabilityStillExpiresAtDeadline() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(1));
        AttemptEntity closed = attempt(attemptId, AttemptStatus.FAILED, false, NOW.minusMinutes(2));
        when(checkpoints.find(attemptId)).thenReturn(pending, closed);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(checkpoints.acknowledgeProvisioning(attemptId)).thenReturn(pending);
        when(checkpoints.recordWorkspaceReady(attemptId)).thenReturn(pending);
        when(operations.practicalProvisioningStatus(any())).thenReturn(
                readyWith(null, null, null, null, null, FIXED_INSTANT.minusSeconds(1)));

        continuation.reconcile(attemptId);

        verify(closure).closeProvisioningAsCancelled(eq(attemptId), any());
        verify(operations, never()).reserve(any(), any(), any());
        verify(operations, never()).activatePractical(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("ALREADY_ACTIVATED during abort reconciles to the active pair instead of cancelling")
    void alreadyActivatedDuringAbortReconcilesToActive() {
        UUID attemptId = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setActivationKey(key);
        pending.setActivationStartedAt(NOW.minusMinutes(1));
        pending.setActivationDeadline(NOW.plusMinutes(29));
        pending.setReservationConfirmedAt(NOW.minusMinutes(1));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(2));
        pending.setPracticalAbortRequestedAt(NOW.minusSeconds(30));
        pending.setPracticalAbortReason("PREPARATION_TIMEOUT");
        AttemptEntity active = attempt(attemptId, AttemptStatus.STARTED, true, NOW.minusMinutes(1));
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(operations.abortPractical(any(), any(), any(), any())).thenThrow(
                new PracticalAttemptProvisioningException("PRACTICAL_ALREADY_ACTIVATED",
                        HttpStatus.CONFLICT, "already active", null, false));
        when(operations.practicalProvisioningStatus(any())).thenReturn(activated(key, NOW.minusMinutes(1)));
        when(opening.confirmAsyncActivation(attemptId, key)).thenReturn(active);

        assertThat(continuation.reconcile(pending.getId()).getStatus()).isEqualTo(AttemptStatus.STARTED);
        verify(opening).confirmAsyncActivation(attemptId, key);
        verify(closure, never()).closeProvisioningAsCancelled(any(), any());
    }

    @Test
    void legacyReservationRefusalDoesNotClaimThatNothingWasReserved() {
        UUID id = UUID.randomUUID();
        AttemptEntity pending = attempt(id, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setReservationGeneration(1);
        pending.setReservationRequestedAt(NOW.minusSeconds(30));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(1));
        pending.setPinnedItemInstanceIds("");
        when(checkpoints.find(id)).thenReturn(pending);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(checkpoints.acknowledgeProvisioning(id)).thenReturn(pending);
        when(checkpoints.recordWorkspaceReady(id)).thenReturn(pending);
        when(checkpoints.beginReservation(id, true)).thenReturn(pending);
        when(operations.practicalProvisioningStatus(any())).thenReturn(ready(true, true, true, true, "s-1"));
        when(operations.reserve(any(), any(), eq(1))).thenThrow(
                new AccountingReservationRejectedException("RESERVATION_RECONCILIATION_REQUIRED", null));
        doAnswer(invocation -> { pending.setReleaseRequestedAt(NOW); return pending; })
                .when(checkpoints).beginRelease(eq(id), any());

        assertThatThrownBy(() -> continuation.reconcile(pending.getId()))
                .isInstanceOf(AccountingReconciliationRequiredException.class);

        verify(checkpoints).rejectReservation(eq(id), eq(1), eq(true), any());
        verify(closure, never()).closeProvisioningAsCancelled(any(), any());
    }

    @Test
    void reconciliationRequirementIsPersistedAndStopsFurtherRelease() {
        UUID id = UUID.randomUUID();
        AttemptEntity pending = attempt(id, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setReservationGeneration(1);
        pending.setReservationRequestedAt(NOW.minusSeconds(30));
        pending.setReleaseRequestedAt(NOW.minusSeconds(10));
        pending.setReleaseKey(UUID.randomUUID());
        when(checkpoints.find(id)).thenReturn(pending);
        when(operations.practicalProvisioningStatus(any())).thenReturn(ready(true, true, true, true, "s-1"));
        doThrow(new AccountingReconciliationRequiredException(null)).when(operations)
                .releasePractical(any(), eq(1), any());
        doAnswer(invocation -> { pending.setReleaseReconciliationRequired(true); return null; })
                .when(checkpoints).requireReleaseReconciliation(eq(id), eq(1), any());

        assertThatThrownBy(() -> continuation.reconcile(id))
                .isInstanceOf(AccountingReconciliationRequiredException.class);
        continuation.reconcile(id);

        verify(operations, times(1)).releasePractical(any(), eq(1), any());
        verify(checkpoints, never()).confirmRelease(eq(id), any(), any());
        assertThat(pending.getReleaseConfirmedAt()).isNull();
    }

    @Test
    void concurrentReconciliationStopsContinuationAfterReleaseResponse() {
        UUID id = UUID.randomUUID();
        AttemptEntity pending = attempt(id, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setReservationGeneration(1);
        pending.setReservationRequestedAt(NOW.minusSeconds(30));
        pending.setReleaseRequestedAt(NOW.minusSeconds(10));
        pending.setReleaseKey(UUID.randomUUID());
        pending.setPracticalAbortRequestedAt(NOW.minusSeconds(5));
        when(checkpoints.find(id)).thenReturn(pending);
        when(operations.practicalProvisioningStatus(any())).thenReturn(ready(true, true, true, true, "s-1"));
        doAnswer(invocation -> {
            pending.setReleaseReconciliationRequired(true);
            return pending;
        }).when(checkpoints).confirmRelease(eq(id), any(), any());

        continuation.reconcile(id);

        verify(operations, never()).abortPractical(any(), any(), any(), any());
        verify(closure, never()).closeProvisioningAsCancelled(any(), any());
    }

    @Test
    @DisplayName("An ambiguous reservation is released before the technical abort closes the attempt")
    void ambiguousReservationIsReleasedBeforeAbortClosure() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setProvisioningRequestedAt(NOW.minusMinutes(2));
        pending.setReservationGeneration(1);
        pending.setReservationRequestedAt(NOW.minusSeconds(30));
        pending.setPracticalAbortRequestedAt(NOW.minusSeconds(20));
        pending.setPracticalAbortReason("PREPARATION_TIMEOUT");
        AttemptEntity closed = attempt(attemptId, AttemptStatus.FAILED, false, NOW.minusMinutes(2));
        when(checkpoints.find(attemptId)).thenReturn(pending, closed);
        doAnswer(invocation -> {
            pending.setReleaseKey(invocation.getArgument(1, UUID.class));
            pending.setReleaseRequestedAt(NOW);
            return pending;
        }).when(checkpoints).beginRelease(eq(attemptId), any());
        doAnswer(invocation -> {
            pending.setReleaseConfirmedAt(NOW);
            pending.setReservationRequestedAt(null);
            pending.setReservationConfirmedAt(null);
            pending.setLifeHoldId(null);
            return pending;
        }).when(checkpoints).confirmRelease(eq(attemptId), any(), any());

        continuation.reconcile(attemptId);

        InOrder order = inOrder(operations, closure);
        order.verify(operations).releasePractical(any(), eq(1), any());
        order.verify(closure).closeProvisioningAsCancelled(eq(attemptId), eq("PREPARATION_TIMEOUT"));
        assertThat(pending.getReservationRequestedAt()).isNull();
        assertThat(pending.getReservationConfirmedAt()).isNull();
        assertThat(pending.getReleaseConfirmedAt()).isNotNull();
    }

    @Test
    @DisplayName("A transient abort answer never closes or compensates locally")
    void transientAbortKeepsPendingWithoutCompensation() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        pending.setPracticalAbortRequestedAt(NOW.minusSeconds(30));
        pending.setPracticalAbortReason("PREPARATION_TIMEOUT");
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(operations.abortPractical(any(), any(), any(), any())).thenThrow(
                new PracticalAttemptProvisioningException("PRACTICAL_ABORT_UNAVAILABLE",
                        HttpStatus.SERVICE_UNAVAILABLE, "unknown"));

        assertThatThrownBy(() -> continuation.reconcile(attemptId))
                .isInstanceOf(PracticalAttemptProvisioningException.class);
        verify(checkpoints, never()).confirmAbort(attemptId);
        verify(closure, never()).closeProvisioningAsCancelled(any(), any());
    }

    @Test
    @DisplayName("The workspace creation carries the frozen AI policy and the attempt mode")
    void workspaceCreationCarriesTheFrozenAiPolicyAndTheAttemptMode() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(opening.freezeAiPolicy(eq(attemptId), anyBoolean())).thenReturn(AiPolicy.ASSISTED);
        when(opening.provisioningTerms(any())).thenReturn(new AttemptOpeningTransactions.ProvisioningTerms(
                FIXED_INSTANT.plus(Duration.ofHours(24)), false,
                new ItemReservationPolicy(false, List.of(), 0), null, true, true, GradingMode.AUTOMATIC));
        when(operations.provisionPracticalAsync(any())).thenThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "unavailable"));

        assertThatThrownBy(() -> continuation.reconcile(attemptId))
                .isInstanceOf(PracticalAttemptProvisioningException.class);

        ArgumentCaptor<AttemptProvisioningContext> context = ArgumentCaptor.forClass(AttemptProvisioningContext.class);
        verify(operations).provisionPracticalAsync(context.capture());
        assertThat(context.getValue().aiPolicy()).isEqualTo(AiPolicy.ASSISTED);
        assertThat(context.getValue().attemptMode()).isEqualTo(AttemptMode.ASSESSMENT);
    }

    @Test
    @DisplayName("A definitive create rejection closes once after the durable missing-row abort fence")
    void definitiveCreateRejectionClosesOnceWithMissingRowFenceAck() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        AttemptEntity closed = attempt(attemptId, AttemptStatus.FAILED, false, NOW.minusMinutes(2));
        when(checkpoints.find(attemptId)).thenReturn(pending, closed);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(operations.provisionPracticalAsync(any())).thenThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_REJECTED", HttpStatus.BAD_GATEWAY, "rejected before persisting"));
        when(operations.abortPractical(any(), any(), any(), any())).thenAnswer(invocation ->
                new PracticalAttemptAbortResponse(attemptId, "ABORTED", invocation.getArgument(1, UUID.class),
                        FIXED_INSTANT, false, "PROVIDER_TERMINAL_FAILURE", 0, 0, "NOT_REQUIRED", true, null));

        assertThatThrownBy(() -> continuation.reconcile(attemptId))
                .isInstanceOf(PracticalAttemptProvisioningException.class);

        verify(operations, never()).reserve(any(), any(), any());
        verify(checkpoints).markAbortRequested(attemptId, "PROVIDER_TERMINAL_FAILURE");
        verify(checkpoints).confirmAbort(attemptId);
        verify(closure).closeProvisioningAsCancelled(eq(attemptId), any());

        continuation.reconcile(attemptId);

        verify(operations, times(1)).abortPractical(any(), any(), any(), any());
        verify(closure, times(1)).closeProvisioningAsCancelled(eq(attemptId), any());
    }

    @Test
    @DisplayName("An ambiguous create answer never requests an abort before a fence ACK")
    void ambiguousCreateNeverRequestsAbortOrCloses() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(operations.provisionPracticalAsync(any())).thenThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "the create answer was lost"));
        when(operations.abortPractical(any(), any(), any(), any())).thenAnswer(invocation ->
                new PracticalAttemptAbortResponse(attemptId, "ABORTED", invocation.getArgument(1, UUID.class),
                        FIXED_INSTANT, false, "PROVIDER_TERMINAL_FAILURE", 0, 0, "NOT_REQUIRED", true, null));

        assertThatThrownBy(() -> continuation.reconcile(pending.getId()))
                .isInstanceOf(PracticalAttemptProvisioningException.class);

        verify(operations, never()).abortPractical(any(), any(), any(), any());
        verify(checkpoints, never()).markAbortRequested(any(), any());
        verify(closure, never()).closeProvisioningAsCancelled(any(), any());
    }

    @Test
    @DisplayName("retryAbort covers early return, local owned abort with activation, and sendable retry outcomes")
    void retryAbortHandlesEarlyReturnOwnedAndSendablePaths() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity noAbort = attempt(attemptId, AttemptStatus.FAILED, false, NOW.minusMinutes(10));
        when(checkpoints.find(attemptId)).thenReturn(noAbort);
        continuation.retryAbort(attemptId);
        verify(checkpoints, never()).confirmAbort(any());

        AttemptEntity ownedWithActivation = attempt(attemptId, AttemptStatus.FAILED, false, NOW.minusMinutes(10));
        ownedWithActivation.setPracticalAbortRequestedAt(NOW.minusMinutes(1));
        ownedWithActivation.setPracticalAbortReason("DESKTOP_WAIT_LIFETIME_EXPIRED");
        ownedWithActivation.setActivationStartedAt(NOW.minusSeconds(30));
        when(checkpoints.find(attemptId)).thenReturn(ownedWithActivation);
        when(operations.practicalProvisioningStatus(any()))
                .thenReturn(readyWith(true, true, true, true, "s-1", null))
                .thenReturn(aborted("DESKTOP_WAIT_LIFETIME_EXPIRED"));

        continuation.retryAbort(attemptId);
        verify(checkpoints, never()).confirmAbort(any());

        continuation.retryAbort(attemptId);
        verify(checkpoints).confirmAbort(attemptId);

        AttemptEntity sendable = attempt(attemptId, AttemptStatus.FAILED, false, NOW.minusMinutes(10));
        sendable.setPracticalAbortRequestedAt(NOW.minusMinutes(1));
        sendable.setPracticalAbortReason("PREPARATION_TIMEOUT");
        when(checkpoints.find(attemptId)).thenReturn(sendable);
        when(operations.abortPractical(any(), any(), eq("PREPARATION_TIMEOUT"), any()))
                .thenThrow(new PracticalAttemptProvisioningException("ERR", HttpStatus.SERVICE_UNAVAILABLE, "down"))
                .thenThrow(new PracticalAttemptProvisioningException("ERR", HttpStatus.SERVICE_UNAVAILABLE, "down"))
                .thenReturn(new PracticalAttemptAbortResponse(attemptId, "ABORTED", UUID.randomUUID(),
                        FIXED_INSTANT, false, "PREPARATION_TIMEOUT", 0, 0, "NOT_REQUIRED", true, null));
        when(operations.practicalProvisioningStatus(any()))
                .thenThrow(new PracticalAttemptProvisioningException("ERR", HttpStatus.SERVICE_UNAVAILABLE, "down"))
                .thenReturn(aborted("PREPARATION_TIMEOUT"));

        continuation.retryAbort(attemptId);
        verify(checkpoints, times(1)).confirmAbort(attemptId);

        continuation.retryAbort(attemptId);
        verify(checkpoints, times(2)).confirmAbort(attemptId);

        continuation.retryAbort(attemptId);
        verify(checkpoints, times(3)).confirmAbort(attemptId);
    }

    @Test
    @DisplayName("Pending release handles peer abort, remote activation mismatch, unfenced release, and deadline")
    void pendingReleaseHandlesPeerAbortActivationMismatchUnfencedAndDeadline() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity owed = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(5));
        owed.setReleaseRequestedAt(NOW.minusMinutes(1));
        owed.setReleaseKey(UUID.randomUUID());
        owed.setReservationGeneration(1);

        when(checkpoints.find(attemptId)).thenReturn(owed);
        when(operations.practicalProvisioningStatus(any())).thenReturn(aborted("PROVIDER_TERMINAL_FAILURE"));

        continuation.reconcile(attemptId);
        verify(checkpoints).confirmAbort(attemptId);
        verify(closure).closeProvisioningAsCancelled(eq(attemptId), any());

        when(operations.practicalProvisioningStatus(any())).thenReturn(activated(UUID.randomUUID(), NOW));
        assertThatThrownBy(() -> continuation.reconcile(attemptId))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .extracting("code")
                .isEqualTo("PRACTICAL_ACTIVATION_IDENTITY_MISMATCH");

        owed.setReservationGeneration(null);
        when(operations.practicalProvisioningStatus(any()))
                .thenReturn(readyWith(true, true, true, true, "s-1", FIXED_INSTANT.plusSeconds(60)));
        assertThatThrownBy(() -> continuation.reconcile(attemptId))
                .isInstanceOf(AccountingReservationException.class)
                .extracting("code")
                .isEqualTo("ACCOUNTING_RESERVATION_RELEASE_UNFENCED");

        owed.setReservationGeneration(1);
        AttemptEntity releasedPending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(5));
        doReturn(releasedPending).when(checkpoints).confirmRelease(eq(attemptId), eq(1), any());
        assertThat(continuation.reconcile(attemptId)).isSameAs(releasedPending);

        PracticalWorkspaceStatus expiredAbsolute = new PracticalWorkspaceStatus(
                PracticalWorkspaceStatus.State.READY, null, true, true, true, true, "s-1",
                FIXED_INSTANT, FIXED_INSTANT.minusSeconds(10), FIXED_INSTANT.minusSeconds(5),
                null, null, null, null, null, "PENDING", "NOT_REQUIRED", null);
        when(operations.practicalProvisioningStatus(any())).thenReturn(expiredAbsolute);
        when(operations.abortPractical(any(), any(), any(), any())).thenAnswer(invocation ->
                new PracticalAttemptAbortResponse(attemptId, "ABORTED", invocation.getArgument(1, UUID.class),
                        FIXED_INSTANT, false, "ABSOLUTE_DEADLINE_BEFORE_ACTIVATION", 0, 0, "NOT_REQUIRED", true, null));

        continuation.reconcile(attemptId);
        verify(checkpoints).markAbortRequested(attemptId, "ABSOLUTE_DEADLINE_BEFORE_ACTIVATION");
    }

    @Test
    @DisplayName("An in-flight round uses the stored selection and generation")
    void inFlightRoundUsesPersistedSelection() {
        UUID attemptId = UUID.randomUUID();
        UUID item1 = UUID.randomUUID();
        UUID item2 = UUID.randomUUID();
        AttemptEntity withPinned = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(1));
        withPinned.setReservationGeneration(1);
        withPinned.setPinnedItemInstanceIds(item1 + " , " + item2 + ",");
        when(checkpoints.find(attemptId)).thenReturn(withPinned);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(withPinned);
        when(checkpoints.acknowledgeProvisioning(attemptId)).thenReturn(withPinned);
        when(checkpoints.recordWorkspaceReady(attemptId)).thenReturn(withPinned);
        when(checkpoints.beginReservation(attemptId, true)).thenReturn(withPinned);
        when(operations.provisionPracticalAsync(any()))
                .thenReturn(readyWith(false, true, false, false, null, FIXED_INSTANT.plusSeconds(600)));
        when(operations.reserve(any(), any(), eq(1))).thenReturn(new ReservationOutcome(null, List.of()));
        when(checkpoints.confirmReservation(eq(attemptId), any(), any(), eq(1))).thenAnswer(inv -> {
            withPinned.setReservationConfirmedAt(NOW);
            return withPinned;
        });
        when(checkpoints.saveActivationIntent(eq(attemptId), any(), any(), any())).thenAnswer(inv -> {
            withPinned.setActivationKey(inv.getArgument(1));
            withPinned.setActivationStartedAt(inv.getArgument(2));
            return withPinned;
        });
        AttemptEntity started = attempt(attemptId, AttemptStatus.STARTED, true, NOW.minusMinutes(1));
        when(opening.confirmAsyncActivation(eq(attemptId), any())).thenReturn(started);

        AttemptEntity result = continuation.reconcile(attemptId);
        assertThat(result).isSameAs(started);
        verify(operations).reserve(any(), eq(List.of(item1, item2)), eq(1));
    }

    @Test
    @DisplayName("Provisioning FAILED, non-READY timeout/pending, and ProblemDetail failures behave per contract")
    void provisioningFailedAndNonReadyAndProblemDetailBehavePerContract() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity pending = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(1));
        when(checkpoints.find(attemptId)).thenReturn(pending);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(pending);
        when(checkpoints.acknowledgeProvisioning(attemptId)).thenReturn(pending);
        when(operations.abortPractical(any(), any(), any(), any())).thenAnswer(invocation ->
                new PracticalAttemptAbortResponse(attemptId, "ABORTED", invocation.getArgument(1, UUID.class),
                        FIXED_INSTANT, false, "PROVIDER_TERMINAL_FAILURE", 0, 0, "NOT_REQUIRED", true, null));

        PracticalWorkspaceStatus failedStatus = new PracticalWorkspaceStatus(
                PracticalWorkspaceStatus.State.FAILED, "DISK_FULL", false, false, false, false, null,
                null, null, null, null, null, null, null, null, "FAILED", "NOT_REQUIRED", null);
        when(operations.provisionPracticalAsync(any())).thenReturn(failedStatus);
        continuation.reconcile(attemptId);
        verify(opening).recordPracticalWorkspaceFailure(attemptId, "DISK_FULL", null);
        verify(closure).closeProvisioningAsCancelled(attemptId, "PRACTICAL_PROVISIONING_FAILED: DISK_FULL");

        pending.setPracticalAbortRequestedAt(null);
        pending.setPracticalAbortConfirmedAt(null);
        pending.setProvisioningRequestedAt(NOW.minusSeconds(30));
        PracticalWorkspaceStatus provisioningStatus = new PracticalWorkspaceStatus(
                PracticalWorkspaceStatus.State.PROVISIONING, null, false, false, false, false, null,
                null, null, null, null, null, null, null, null, "PENDING", "NOT_REQUIRED", null);
        when(operations.practicalProvisioningStatus(any())).thenReturn(provisioningStatus);
        assertThat(continuation.reconcile(attemptId)).isSameAs(pending);

        pending.setCreatedAt(NOW.minusMinutes(20));
        continuation.reconcile(attemptId);
        verify(checkpoints).markAbortRequested(attemptId, "PREPARATION_TIMEOUT");

        pending.setPracticalAbortRequestedAt(null);
        pending.setPracticalAbortConfirmedAt(null);
        pending.setProvisioningRequestedAt(null);
        pending.setCreatedAt(NOW.minusMinutes(2));
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_GATEWAY);
        problem.setProperty("code", "UPSTREAM_BROKEN");
        when(operations.provisionPracticalAsync(any()))
                .thenThrow(new PracticalAttemptProblemException(HttpStatus.BAD_GATEWAY, problem, null, null));
        assertThatThrownBy(() -> continuation.reconcile(attemptId))
                .isInstanceOf(PracticalAttemptProblemException.class);
        verify(closure).closeProvisioningAsCancelled(attemptId, "PRACTICAL_PROVISIONING_FAILED: UPSTREAM_BROKEN");
    }

    @Test
    @DisplayName("reconcileActivation covers definitive failure, transient throw, peer abort, FAILED, mismatch, resend")
    void reconcileActivationCoversAllOutcomes() {
        UUID attemptId = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        AttemptEntity activating = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(2));
        activating.setActivationStartedAt(NOW.minusSeconds(10));
        activating.setActivationDeadline(NOW.plusMinutes(30));
        activating.setActivationKey(key);
        when(checkpoints.find(attemptId)).thenReturn(activating);
        when(operations.abortPractical(any(), any(), any(), any())).thenAnswer(invocation ->
                new PracticalAttemptAbortResponse(attemptId, "ABORTED", invocation.getArgument(1, UUID.class),
                        FIXED_INSTANT, false, "ACTIVATION_REFUSED", 0, 0, "NOT_REQUIRED", true, null));

        doThrow(new PracticalAttemptProvisioningException("TEMP", HttpStatus.SERVICE_UNAVAILABLE, "retry"))
                .when(operations).practicalProvisioningStatus(any());
        assertThatThrownBy(() -> continuation.reconcile(attemptId))
                .isInstanceOf(PracticalAttemptProvisioningException.class);

        doThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_ACTIVATION_DEADLINE_PASSED", HttpStatus.BAD_GATEWAY, "late", null, true))
                .when(operations).practicalProvisioningStatus(any());
        continuation.reconcile(attemptId);
        verify(checkpoints).markAbortRequested(attemptId, "ABSOLUTE_DEADLINE_BEFORE_ACTIVATION");

        activating.setPracticalAbortRequestedAt(null);
        activating.setPracticalAbortConfirmedAt(null);
        doReturn(aborted("PROVIDER_TERMINAL_FAILURE")).when(operations).practicalProvisioningStatus(any());
        continuation.reconcile(attemptId);
        verify(checkpoints, times(2)).confirmAbort(attemptId);

        activating.setPracticalAbortRequestedAt(null);
        activating.setPracticalAbortConfirmedAt(null);
        PracticalWorkspaceStatus failed = new PracticalWorkspaceStatus(
                PracticalWorkspaceStatus.State.FAILED, null, true, true, true, true, "s-1",
                null, null, null, null, null, null, null, null, "FAILED", "NOT_REQUIRED", null);
        when(operations.practicalProvisioningStatus(any())).thenReturn(failed);
        continuation.reconcile(attemptId);
        verify(checkpoints, times(2)).markAbortRequested(attemptId, "PROVIDER_TERMINAL_FAILURE");

        activating.setPracticalAbortRequestedAt(null);
        activating.setPracticalAbortConfirmedAt(null);
        when(operations.practicalProvisioningStatus(any())).thenReturn(activated(UUID.randomUUID(), NOW));
        assertThatThrownBy(() -> continuation.reconcile(attemptId))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .extracting("code")
                .isEqualTo("PRACTICAL_ACTIVATION_IDENTITY_MISMATCH");

        when(operations.practicalProvisioningStatus(any()))
                .thenReturn(readyWith(true, true, true, true, "s-1", FIXED_INSTANT.plusSeconds(60)));
        when(operations.activatePractical(any(), eq(key), any(), any(), eq("s-1")))
                .thenReturn(new PracticalAttemptActivationResponse(attemptId, "ACTIVE", FIXED_INSTANT,
                        FIXED_INSTANT, FIXED_INSTANT.plusSeconds(1800), true, false, key, "s-1"));
        AttemptEntity started = attempt(attemptId, AttemptStatus.STARTED, true, NOW.minusMinutes(2));
        when(opening.confirmAsyncActivation(attemptId, key)).thenReturn(started);
        assertThat(continuation.reconcile(attemptId)).isSameAs(started);
    }

    @Test
    @DisplayName("sendActivation handles invalid response, ALREADY_ACTIVATED reconcile, transient throw, and RECOVERY")
    void sendActivationAndRecoveryCoverRemainingPaths() {
        UUID attemptId = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        AttemptEntity ready = attempt(attemptId, AttemptStatus.PROVISIONING, false, NOW.minusMinutes(1));
        ready.setCategory(ChallengeCategory.RECOVERY);
        ready.setWorkspaceDeadline(null);
        ready.setReservationConfirmedAt(NOW);
        ready.setActivationKey(key);
        ready.setActivationDeadline(NOW.plusMinutes(30));

        when(opening.provisioningTerms(any())).thenReturn(new AttemptOpeningTransactions.ProvisioningTerms(
                null, false, new ItemReservationPolicy(false, List.of(), 0),
                null, false, false, GradingMode.AUTOMATIC));
        when(checkpoints.find(attemptId)).thenReturn(ready);
        when(checkpoints.saveWorkspaceDeadline(any(), any())).thenReturn(ready);
        when(checkpoints.acknowledgeProvisioning(attemptId)).thenReturn(ready);
        when(checkpoints.recordWorkspaceReady(attemptId)).thenReturn(ready);
        when(checkpoints.saveActivationIntent(eq(attemptId), any(), any(), any())).thenAnswer(inv -> {
            ready.setActivationKey(key);
            ready.setActivationStartedAt(inv.getArgument(2));
            return ready;
        });
        when(operations.provisionPracticalAsync(any()))
                .thenReturn(readyWith(true, true, true, true, "s-1", FIXED_INSTANT.plusSeconds(300)));

        doReturn(new PracticalAttemptActivationResponse(UUID.randomUUID(), "ACTIVE", FIXED_INSTANT,
                        FIXED_INSTANT, FIXED_INSTANT.plusSeconds(1800), true, false, key, "s-1"))
                .when(operations).activatePractical(any(), eq(key), any(), any(), eq("s-1"));
        assertThatThrownBy(() -> continuation.reconcile(attemptId))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .extracting("code")
                .isEqualTo("PRACTICAL_ACTIVATION_INVALID_RESPONSE");

        doThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_ALREADY_ACTIVATED", HttpStatus.CONFLICT, "already"))
                .when(operations).activatePractical(any(), eq(key), any(), any(), eq("s-1"));
        doReturn(activated(key, NOW)).when(operations).practicalProvisioningStatus(any());
        AttemptEntity started = attempt(attemptId, AttemptStatus.STARTED, true, NOW.minusMinutes(1));
        when(opening.confirmAsyncActivation(attemptId, key)).thenReturn(started);
        assertThat(continuation.reconcile(attemptId)).isSameAs(started);

        doReturn(readyWith(true, true, true, true, "s-1", FIXED_INSTANT.plusSeconds(300)))
                .when(operations).practicalProvisioningStatus(any());
        assertThatThrownBy(() -> continuation.reconcile(attemptId))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .extracting("code")
                .isEqualTo("PRACTICAL_ACTIVATION_IDENTITY_MISMATCH");

        ready.setActivationStartedAt(null);
        doThrow(new PracticalAttemptProvisioningException("TEMP", HttpStatus.SERVICE_UNAVAILABLE, "temp"))
                .when(operations).activatePractical(any(), eq(key), any(), any(), eq("s-1"));
        assertThatThrownBy(() -> continuation.reconcile(attemptId))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .extracting("code")
                .isEqualTo("TEMP");
    }

    private PracticalWorkspaceStatus readyWith(Boolean activationRequired, Boolean supported,
            Boolean desktopRequired, Boolean desktopConnected, String sessionId, Instant technicalDeadline) {
        return new PracticalWorkspaceStatus(PracticalWorkspaceStatus.State.READY, null,
                activationRequired, supported, desktopRequired, desktopConnected, sessionId,
                FIXED_INSTANT, technicalDeadline, null, null, null, null, null, null, "PENDING",
                "NOT_REQUIRED", null);
    }

    private PracticalWorkspaceStatus activated(UUID key, LocalDateTime activatedAt) {
        return new PracticalWorkspaceStatus(PracticalWorkspaceStatus.State.READY, null,
                true, true, true, true, "s-1", FIXED_INSTANT, null, null,
                activatedAt.atZone(ZoneOffset.UTC).toInstant(),
                FIXED_INSTANT.plusSeconds(1800), key, null, null, "ACTIVE", "NOT_REQUIRED", null);
    }

    private PracticalWorkspaceStatus aborted(String reason) {
        return new PracticalWorkspaceStatus(PracticalWorkspaceStatus.State.FAILED, reason,
                true, true, true, true, "s-1", null, null, null, null, null, null,
                FIXED_INSTANT, reason, "ABORTED", "PENDING", null);
    }

    private static void releaseRoundIfConfirmed(AttemptEntity attempt) {
        if (attempt.getReleaseConfirmedAt() == null) {
            return;
        }
        attempt.setReservationGeneration(attempt.getReservationGeneration() == null
                ? 1 : attempt.getReservationGeneration() + 1);
        attempt.setReleaseKey(null);
        attempt.setReleaseRequestedAt(null);
        attempt.setReleaseConfirmedAt(null);
    }

    private static AttemptEntity attempt(UUID attemptId, AttemptStatus status, boolean counts, LocalDateTime createdAt) {
        return AttemptEntity.builder()
                .id(attemptId)
                .organizationId(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .status(status)
                .countsTowardBudget(counts)
                .createdAt(createdAt)
                .workspaceDeadline(FIXED_INSTANT.plusSeconds(86400))
                .build();
    }
}
