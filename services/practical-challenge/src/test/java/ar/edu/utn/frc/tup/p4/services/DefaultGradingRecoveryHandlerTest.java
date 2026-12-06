package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceLimitsProperties;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferencePort;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceState;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPromptRenderer;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryAction;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingRecoveryProperties;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireResponseReader;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DefaultGradingRecoveryHandlerTest {
    private final UUID id = UUID.randomUUID();
    private final UUID token = UUID.randomUUID();
    private final Instant now = Instant.parse("2026-10-23T00:00:00Z");
    private final LlmGradingInferenceStore store = mock(LlmGradingInferenceStore.class);
    private final LlmGradingRecoveryService recovery = mock(LlmGradingRecoveryService.class);
    private final LlmInferenceTransport peer = mock(LlmInferenceTransport.class);
    private final GradingWireResponseReader responses = mock(GradingWireResponseReader.class);
    private final LlmGradingFeedbackService feedback = mock(LlmGradingFeedbackService.class);
    private final GradingPlanLlmAcceptanceService components = mock(GradingPlanLlmAcceptanceService.class);
    private final GradingInferenceRetryService retries = mock(GradingInferenceRetryService.class);
    private final LlmGradingRecoveryService.Claim claim = new LlmGradingRecoveryService.Claim(id, token);
    private final LlmGradingInferenceStore.Snapshot snapshot = mock(LlmGradingInferenceStore.Snapshot.class);
    private DefaultGradingRecoveryHandler handler;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ObjectProvider<LlmInferenceTransport> transport = mock(ObjectProvider.class);
        when(transport.getIfAvailable()).thenReturn(peer);
        handler = new DefaultGradingRecoveryHandler(store, recovery, transport, responses,
                new GradingRecoveryProperties(Duration.ofHours(6), Duration.ofHours(6), Duration.ofHours(24),
                        Duration.ofSeconds(15), Duration.ofSeconds(60), Duration.ofMinutes(10)),
                Clock.fixed(now, ZoneOffset.UTC), feedback, components, retries,
                new GradingInferenceLimitsProperties(240000, 8192));
        when(store.find(id)).thenReturn(snapshot);
    }

    @Test
    void aRejectedPlanOperationThatCanBeRetriedIsNotSentToReviewAndTheClaimIsLeftToTheRetry() {
        when(snapshot.state()).thenReturn(GradingInferenceState.REJECTED);
        when(store.isPlanOperation(id)).thenReturn(true);
        when(retries.scheduleRetry(id)).thenReturn(true);

        handler.handle(claim);

        verify(components, never()).reject(any(), any());
        verify(recovery, never()).complete(any(), any(), any());
    }

    @Test
    void aRejectedPlanOperationWithoutRetryLeftEndsInReviewAsBefore() {
        when(snapshot.state()).thenReturn(GradingInferenceState.REJECTED);
        when(store.isPlanOperation(id)).thenReturn(true);
        when(retries.scheduleRetry(id)).thenReturn(false);

        handler.handle(claim);

        verify(components).reject(id, GradingPlanRunService.ReviewReason.INFERENCE_FAILED);
        verify(recovery).complete(claim, GradingRecoveryAction.NONE, null);
    }

    @Test
    void aTooLargeRejectionOfPlanWorkEndsInReviewWithItsOwnReason() {
        when(snapshot.state()).thenReturn(GradingInferenceState.REJECTED);
        when(snapshot.outcomeCode()).thenReturn(GradingWireResponseReader.REQUEST_TOO_LARGE);
        when(store.isPlanOperation(id)).thenReturn(true);
        when(retries.scheduleRetry(id)).thenReturn(false);

        handler.handle(claim);

        verify(components).reject(id, GradingPlanRunService.ReviewReason.REQUEST_TOO_LARGE);
        verify(recovery).complete(claim, GradingRecoveryAction.NONE, null);
    }

    @Test
    void aRejectedLegacyInferenceIsNeverRetried() {
        when(snapshot.state()).thenReturn(GradingInferenceState.REJECTED);
        when(store.isPlanOperation(id)).thenReturn(false);

        handler.handle(claim);

        verify(retries, never()).scheduleRetry(any());
        verify(recovery).complete(claim, GradingRecoveryAction.NONE, null);
    }

    @Test
    void aLaterAttemptTravelsUnderItsOwnWireIdentityEvenThoughTheLedgerKeepsTheOriginalOne() {
        var wireId = ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest.wireInferenceId(id, 2);
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED);
        var input = mock(GradingInferenceRequest.class, RETURNS_DEEP_STUBS);
        when(snapshot.request()).thenReturn(input);
        when(input.submission().attemptId()).thenReturn("attempt");
        when(input.submission().courseCohortId()).thenReturn("cohort");
        when(snapshot.prompt()).thenReturn(new GradingPromptRenderer.RenderedPrompt(
                id, "a".repeat(64), "v1", "system", "{}", "{}"));
        when(store.attemptNo(id)).thenReturn(2);
        when(store.claim(id)).thenReturn(Optional.of(new LlmGradingInferenceStore.DispatchClaim(token, snapshot)));
        var response = new LlmInferenceTransport.Response(202, "{}", null);
        when(peer.post(eq("cohort"), eq(wireId), any())).thenReturn(response);
        var unknown = mock(GradingInferencePort.Unknown.class);
        when(store.retainWireRequest(eq(id), any(), any())).thenAnswer(call -> call.getArgument(1));
        when(responses.read(eq(input), eq(wireId), any(), eq(response))).thenReturn(unknown);
        when(store.record(id, token, unknown)).thenReturn(snapshot);
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED, GradingInferenceState.UNKNOWN);

        handler.handle(claim);

        var body = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(peer).post(eq("cohort"), eq(wireId), body.capture());
        org.assertj.core.api.Assertions.assertThat(wireId).isNotEqualTo(id);
        org.assertj.core.api.Assertions.assertThat(body.getValue()).contains("\"inference_id\":\"" + wireId + "\"");
        verify(store).claim(id);
        org.assertj.core.api.Assertions.assertThat(body.getValue())
                .contains("\"timeout_ms\":240000").contains("\"max_output_tokens\":8192");
    }

    @Test
    @SuppressWarnings("unchecked")
    void theFirstDispatchSendsTheConfiguredDeadlineAndOutputBound() {
        ObjectProvider<LlmInferenceTransport> transport = mock(ObjectProvider.class);
        when(transport.getIfAvailable()).thenReturn(peer);
        var configured = new DefaultGradingRecoveryHandler(store, recovery, transport, responses,
                new GradingRecoveryProperties(Duration.ofHours(6), Duration.ofHours(6), Duration.ofHours(24),
                        Duration.ofSeconds(15), Duration.ofSeconds(60), Duration.ofMinutes(10)),
                Clock.fixed(now, ZoneOffset.UTC), feedback, components, retries,
                new GradingInferenceLimitsProperties(90000, 4096));
        var wireId = ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest.wireInferenceId(id, 1);
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED);
        var input = mock(GradingInferenceRequest.class, RETURNS_DEEP_STUBS);
        when(snapshot.request()).thenReturn(input);
        when(input.submission().attemptId()).thenReturn("attempt");
        when(input.submission().courseCohortId()).thenReturn("cohort");
        when(snapshot.prompt()).thenReturn(new GradingPromptRenderer.RenderedPrompt(
                id, "a".repeat(64), "v1", "system", "{}", "{}"));
        when(store.attemptNo(id)).thenReturn(1);
        when(store.claim(id)).thenReturn(Optional.of(new LlmGradingInferenceStore.DispatchClaim(token, snapshot)));
        var response = new LlmInferenceTransport.Response(202, "{}", null);
        when(peer.post(eq("cohort"), eq(wireId), any())).thenReturn(response);
        var unknown = mock(GradingInferencePort.Unknown.class);
        when(store.retainWireRequest(eq(id), any(), any())).thenAnswer(call -> call.getArgument(1));
        when(responses.read(eq(input), eq(wireId), any(), eq(response))).thenReturn(unknown);
        when(store.record(id, token, unknown)).thenReturn(snapshot);
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED, GradingInferenceState.UNKNOWN);

        configured.handle(claim);

        var body = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(peer).post(eq("cohort"), eq(wireId), body.capture());
        org.assertj.core.api.Assertions.assertThat(body.getValue())
                .contains("\"timeout_ms\":90000").contains("\"max_output_tokens\":4096")
                .doesNotContain("15000").doesNotContain("2048");
    }

    @Test
    void aRepairAttemptSendsTheSchemaViolationsOfThePreviousAnswerWithoutTouchingTheRetainedPrompt() {
        var wireId = ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest.wireInferenceId(id, 2);
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED);
        var input = mock(GradingInferenceRequest.class, RETURNS_DEEP_STUBS);
        when(snapshot.request()).thenReturn(input);
        when(input.submission().attemptId()).thenReturn("attempt");
        when(input.submission().courseCohortId()).thenReturn("cohort");
        var retained = new GradingPromptRenderer.RenderedPrompt(id, "a".repeat(64), "v1", "system", "{}", "{}");
        when(snapshot.prompt()).thenReturn(retained);
        when(snapshot.repairNote()).thenReturn("/summary: violates minLength 10");
        when(store.attemptNo(id)).thenReturn(2);
        when(store.claim(id)).thenReturn(Optional.of(new LlmGradingInferenceStore.DispatchClaim(token, snapshot)));
        var response = new LlmInferenceTransport.Response(202, "{}", null);
        when(peer.post(eq("cohort"), eq(wireId), any())).thenReturn(response);
        var unknown = mock(GradingInferencePort.Unknown.class);
        when(store.retainWireRequest(eq(id), any(), any())).thenAnswer(call -> call.getArgument(1));
        when(responses.read(eq(input), eq(wireId), any(), eq(response))).thenReturn(unknown);
        when(store.record(id, token, unknown)).thenReturn(snapshot);
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED, GradingInferenceState.UNKNOWN);

        handler.handle(claim);

        var body = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(peer).post(eq("cohort"), eq(wireId), body.capture());
        org.assertj.core.api.Assertions.assertThat(body.getValue())
                .contains("Your previous answer was rejected", "/summary", "must be at least 10 characters long");
        org.assertj.core.api.Assertions.assertThat(retained.systemInstructions()).isEqualTo("system");
    }

    @Test
    void preparedWorkIsPostedInsteadOfLookingUpAnOperationThatNeverExisted() {
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED);
        var input = mock(GradingInferenceRequest.class, RETURNS_DEEP_STUBS);
        when(snapshot.request()).thenReturn(input);
        when(input.submission().attemptId()).thenReturn("attempt");
        when(input.submission().courseCohortId()).thenReturn("cohort");
        when(snapshot.prompt()).thenReturn(new GradingPromptRenderer.RenderedPrompt(
                id, "a".repeat(64), "v1", "system", "{}", "{}"));
        when(store.claim(id)).thenReturn(Optional.of(new LlmGradingInferenceStore.DispatchClaim(token, snapshot)));
        var response = new LlmInferenceTransport.Response(202, "{}", null);
        when(peer.post(eq("cohort"), eq(id), any())).thenReturn(response);
        var unknown = mock(GradingInferencePort.Unknown.class);
        when(store.retainWireRequest(eq(id), any(), any())).thenAnswer(call -> call.getArgument(1));
        when(responses.read(eq(input), eq(id), any(), eq(response))).thenReturn(unknown);
        when(store.record(id, token, unknown)).thenReturn(snapshot);
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED, GradingInferenceState.UNKNOWN);

        handler.handle(claim);

        var body = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(peer).post(eq("cohort"), eq(id), body.capture());
        // The first dispatch carries the configured bounds; llm-service clamps the output bound to its own cap.
        org.assertj.core.api.Assertions.assertThat(body.getValue())
                .contains("\"max_output_tokens\":8192").contains("\"timeout_ms\":240000");
        verify(peer, never()).get(any(), any());
        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofHours(6)));
    }

    @Test
    void completedPlanWorkIsAcceptedPrivatelyAndNeverPublishesALegacySubtotal() {
        when(snapshot.state()).thenReturn(GradingInferenceState.COMPLETED);
        when(store.isPlanOperation(id)).thenReturn(true);
        handler.handle(claim);
        var order = inOrder(components, recovery);
        order.verify(components).accept(id);
        order.verify(recovery).complete(claim, GradingRecoveryAction.NONE, null);
        verify(feedback, never()).publishAutomatic(any());
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void completedWorkIsPublishedBeforeItsRecoveryScheduleIsCleared() {
        when(snapshot.state()).thenReturn(GradingInferenceState.COMPLETED);

        handler.handle(claim);

        var order = inOrder(feedback, recovery);
        order.verify(feedback).publishAutomatic(id);
        order.verify(recovery).complete(claim, GradingRecoveryAction.NONE, null);
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void uncertainWorkOnlyLooksUpTheSameOperationAndRetainsItsWireHash() {
        when(snapshot.state()).thenReturn(GradingInferenceState.UNKNOWN);
        var input = mock(GradingInferenceRequest.class, RETURNS_DEEP_STUBS);
        when(input.submission().courseCohortId()).thenReturn("cohort");
        when(snapshot.request()).thenReturn(input);
        when(store.wireRequest(id)).thenReturn("retained bytes");
        var response = new LlmInferenceTransport.Response(202, "{}", null);
        when(peer.get("cohort", id)).thenReturn(response);
        var outcome = new GradingInferencePort.Unknown();
        when(responses.read(eq(input), eq(id), any(), eq(response))).thenReturn(outcome);
        when(store.recordReconciled(id, outcome)).thenReturn(snapshot);

        handler.handle(claim);

        verify(peer, never()).post(any(), any(), any());
        verify(peer).get("cohort", id);
        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofHours(6)));
    }

    @Test
    void anAcceptedDispatchIsLookedUpSoonAndNeverPostedAgain() {
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED);
        when(snapshot.attemptStartedAt()).thenReturn(now.minusSeconds(5));
        var input = mock(GradingInferenceRequest.class, RETURNS_DEEP_STUBS);
        when(snapshot.request()).thenReturn(input);
        when(input.submission().attemptId()).thenReturn("attempt");
        when(input.submission().courseCohortId()).thenReturn("cohort");
        when(snapshot.prompt()).thenReturn(new GradingPromptRenderer.RenderedPrompt(
                id, "a".repeat(64), "v1", "system", "{}", "{}"));
        when(store.claim(id)).thenReturn(Optional.of(new LlmGradingInferenceStore.DispatchClaim(token, snapshot)));
        var response = new LlmInferenceTransport.Response(202, "{}", null);
        when(peer.post(eq("cohort"), eq(id), any())).thenReturn(response);
        var accepted = new GradingInferencePort.Unknown(true);
        when(store.retainWireRequest(eq(id), any(), any())).thenAnswer(call -> call.getArgument(1));
        when(responses.read(eq(input), eq(id), any(), eq(response))).thenReturn(accepted);
        when(store.record(id, token, accepted)).thenReturn(snapshot);
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED, GradingInferenceState.UNKNOWN);

        handler.handle(claim);

        verify(peer).post(eq("cohort"), eq(id), any());
        verify(peer, never()).get(any(), any());
        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofSeconds(15)));
    }

    @Test
    void anAcceptedOperationIsPolledWithAGrowingWaitCappedAtAMinuteInsideTheWindow() {
        reconcileTo(new GradingInferencePort.Unknown(true), Duration.ofSeconds(8));
        reconcileTo(new GradingInferencePort.Unknown(true), Duration.ofMinutes(2));
        reconcileTo(new GradingInferencePort.Unknown(true), Duration.ofMinutes(8));

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofSeconds(15)));
        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofSeconds(30)));
        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofSeconds(60)));
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void anAcceptedOperationPastThePollWindowFallsBackToTheSlowCadence() {
        reconcileTo(new GradingInferencePort.Unknown(true), Duration.ofMinutes(11));

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofHours(6)));
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void anUncertainLookupInsideTheWindowKeepsPollingBecauseReadingNeverStartsAnInference() {
        reconcileTo(new GradingInferencePort.Unknown(), Duration.ofSeconds(5));

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofSeconds(15)));
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void anUncertainLookupPastTheWindowFallsBackToTheSlowCadence() {
        reconcileTo(new GradingInferencePort.Unknown(), Duration.ofMinutes(11));

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofHours(6)));
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void anUncertainLookupOfADispatchingRowInsideTheWindowKeepsPolling() {
        reconcileTo(GradingInferenceState.DISPATCHING, new GradingInferencePort.Unknown(), Duration.ofSeconds(5));

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofSeconds(15)));
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void anUncertainAnswerToTheDispatchKeepsTheSlowCadenceEvenWhenTheReservationIsYoung() {
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED);
        when(snapshot.attemptStartedAt()).thenReturn(now.minusSeconds(5));
        var input = mock(GradingInferenceRequest.class, RETURNS_DEEP_STUBS);
        when(snapshot.request()).thenReturn(input);
        when(input.submission().attemptId()).thenReturn("attempt");
        when(input.submission().courseCohortId()).thenReturn("cohort");
        when(snapshot.prompt()).thenReturn(new GradingPromptRenderer.RenderedPrompt(
                id, "a".repeat(64), "v1", "system", "{}", "{}"));
        when(store.claim(id)).thenReturn(Optional.of(new LlmGradingInferenceStore.DispatchClaim(token, snapshot)));
        var response = new LlmInferenceTransport.Response(503, "{}", null);
        when(peer.post(eq("cohort"), eq(id), any())).thenReturn(response);
        var unknown = new GradingInferencePort.Unknown();
        when(store.retainWireRequest(eq(id), any(), any())).thenAnswer(call -> call.getArgument(1));
        when(responses.read(eq(input), eq(id), any(), eq(response))).thenReturn(unknown);
        when(store.record(id, token, unknown)).thenReturn(snapshot);
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED, GradingInferenceState.UNKNOWN);

        handler.handle(claim);

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofHours(6)));
    }

    @Test
    void aLookupThatFailsInsideTheWindowIsPolledAgainSoonAndNeverPosts() {
        failingLookup(new IllegalStateException("peer unreachable"), Duration.ofSeconds(5));

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofSeconds(15)));
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void aMalformedReceiptInsideTheWindowIsPolledAgainSoon() {
        when(snapshot.state()).thenReturn(GradingInferenceState.UNKNOWN);
        when(snapshot.attemptStartedAt()).thenReturn(now.minusSeconds(40));
        var input = mock(GradingInferenceRequest.class, RETURNS_DEEP_STUBS);
        when(input.submission().courseCohortId()).thenReturn("cohort");
        when(snapshot.request()).thenReturn(input);
        when(store.wireRequest(id)).thenReturn("retained bytes");
        var response = new LlmInferenceTransport.Response(200, "{}", null);
        when(peer.get("cohort", id)).thenReturn(response);
        when(responses.read(eq(input), eq(id), any(), eq(response)))
                .thenThrow(new IllegalArgumentException("The receipt does not belong to the retained inference"));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> handler.handle(claim))
                .isInstanceOf(IllegalArgumentException.class);

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofSeconds(15)));
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void aLookupThatFailsPastTheWindowKeepsTheSlowCadence() {
        failingLookup(new IllegalStateException("peer unreachable"), Duration.ofMinutes(11));

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofHours(6)));
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void aDispatchThatFailsKeepsTheSlowCadenceBecauseItsOutcomeMayBeUncertain() {
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED);
        when(snapshot.attemptStartedAt()).thenReturn(now.minusSeconds(5));
        var input = mock(GradingInferenceRequest.class, RETURNS_DEEP_STUBS);
        when(snapshot.request()).thenReturn(input);
        when(input.submission().attemptId()).thenReturn("attempt");
        when(input.submission().courseCohortId()).thenReturn("cohort");
        when(snapshot.prompt()).thenReturn(new GradingPromptRenderer.RenderedPrompt(
                id, "a".repeat(64), "v1", "system", "{}", "{}"));
        when(store.claim(id)).thenReturn(Optional.of(new LlmGradingInferenceStore.DispatchClaim(token, snapshot)));
        when(store.retainWireRequest(eq(id), any(), any())).thenAnswer(call -> call.getArgument(1));
        when(peer.post(eq("cohort"), eq(id), any())).thenThrow(new IllegalStateException("connection reset"));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> handler.handle(claim))
                .isInstanceOf(IllegalStateException.class);

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofHours(6)));
    }

    @Test
    void thePollWaitFollowsAGrowthCurveWithExactBoundaries() {
        // age 0 -> the 15 s floor; a quarter of 1 min equals the floor; 3 min -> 45 s;
        // 4 min is where a quarter reaches the 60 s cap; 9 min 59 s stays capped; exactly 10 min is the slow cadence.
        reconcileTo(new GradingInferencePort.Unknown(true), Duration.ZERO);
        reconcileTo(new GradingInferencePort.Unknown(true), Duration.ofMinutes(1));
        reconcileTo(new GradingInferencePort.Unknown(true), Duration.ofMinutes(3));
        reconcileTo(new GradingInferencePort.Unknown(true), Duration.ofMinutes(4));
        reconcileTo(new GradingInferencePort.Unknown(true), Duration.ofSeconds(9 * 60 + 59));
        reconcileTo(new GradingInferencePort.Unknown(true), Duration.ofMinutes(10));

        verify(recovery, org.mockito.Mockito.times(2))
                .complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofSeconds(15)));
        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofSeconds(45)));
        verify(recovery, org.mockito.Mockito.times(2))
                .complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofSeconds(60)));
        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofHours(6)));
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void aReservationInTheFutureCountsAsAgeZeroAndAMissingOneGetsNoWindow() {
        reconcileTo(new GradingInferencePort.Unknown(true), Duration.ofSeconds(-30));
        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofSeconds(15)));

        when(snapshot.attemptStartedAt()).thenReturn(null);
        var input = mock(GradingInferenceRequest.class, RETURNS_DEEP_STUBS);
        when(input.submission().courseCohortId()).thenReturn("cohort");
        when(snapshot.request()).thenReturn(input);
        var response = new LlmInferenceTransport.Response(202, "{}", null);
        when(peer.get("cohort", id)).thenReturn(response);
        var accepted = new GradingInferencePort.Unknown(true);
        when(responses.read(eq(input), eq(id), any(), eq(response))).thenReturn(accepted);
        when(store.recordReconciled(id, accepted)).thenReturn(snapshot);

        handler.handle(claim);

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofHours(6)));
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void aConfirmedNonDispatchKeepsTheRetryDelay() {
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED);
        when(snapshot.attemptStartedAt()).thenReturn(now.minusSeconds(5));
        var input = mock(GradingInferenceRequest.class, RETURNS_DEEP_STUBS);
        when(snapshot.request()).thenReturn(input);
        when(input.submission().attemptId()).thenReturn("attempt");
        when(input.submission().courseCohortId()).thenReturn("cohort");
        when(snapshot.prompt()).thenReturn(new GradingPromptRenderer.RenderedPrompt(
                id, "a".repeat(64), "v1", "system", "{}", "{}"));
        when(store.claim(id)).thenReturn(Optional.of(new LlmGradingInferenceStore.DispatchClaim(token, snapshot)));
        var response = new LlmInferenceTransport.Response(400, "{\"error\":\"validation_error\"}", null);
        when(peer.post(eq("cohort"), eq(id), any())).thenReturn(response);
        var notDispatched = new GradingInferencePort.NotDispatched();
        when(store.retainWireRequest(eq(id), any(), any())).thenAnswer(call -> call.getArgument(1));
        when(responses.read(eq(input), eq(id), any(), eq(response))).thenReturn(notDispatched);
        when(store.record(id, token, notDispatched)).thenReturn(snapshot);
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED, GradingInferenceState.NOT_DISPATCHED);

        handler.handle(claim);

        verify(recovery).complete(claim, GradingRecoveryAction.RETRY_DISPATCH, now.plus(Duration.ofHours(6)));
    }

    private void failingLookup(RuntimeException failure, Duration age) {
        when(snapshot.state()).thenReturn(GradingInferenceState.UNKNOWN);
        when(snapshot.attemptStartedAt()).thenReturn(now.minus(age));
        var input = mock(GradingInferenceRequest.class, RETURNS_DEEP_STUBS);
        when(input.submission().courseCohortId()).thenReturn("cohort");
        when(snapshot.request()).thenReturn(input);
        when(store.wireRequest(id)).thenReturn("retained bytes");
        when(peer.get("cohort", id)).thenThrow(failure);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> handler.handle(claim)).isSameAs(failure);
    }

    private void reconcileTo(GradingInferencePort.Unknown outcome, Duration age) {
        reconcileTo(GradingInferenceState.UNKNOWN, outcome, age);
    }

    private void reconcileTo(GradingInferenceState state, GradingInferencePort.Unknown outcome, Duration age) {
        when(snapshot.state()).thenReturn(state);
        when(snapshot.attemptStartedAt()).thenReturn(now.minus(age));
        var input = mock(GradingInferenceRequest.class, RETURNS_DEEP_STUBS);
        when(input.submission().courseCohortId()).thenReturn("cohort");
        when(snapshot.request()).thenReturn(input);
        when(store.wireRequest(id)).thenReturn("retained bytes");
        var response = new LlmInferenceTransport.Response(202, "{}", null);
        when(peer.get("cohort", id)).thenReturn(response);
        when(responses.read(eq(input), eq(id), any(), eq(response))).thenReturn(outcome);
        when(store.recordReconciled(id, outcome)).thenReturn(snapshot);

        handler.handle(claim);
    }

    @Test
    void publicationUnavailableKeepsCompletedWorkScheduledWithoutAnotherInference() {
        when(snapshot.state()).thenReturn(GradingInferenceState.COMPLETED);
        org.mockito.Mockito.doThrow(new IllegalStateException("review pending")).when(feedback).publishAutomatic(id);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> handler.handle(claim)).isInstanceOf(IllegalStateException.class);

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofHours(6)));
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void completedPublicationFailureInsideTheWindowIsRetriedSoon() {
        failingCompletedPublication(Duration.ofSeconds(5));

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofSeconds(15)));
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void completedPublicationFailureInsideTheWindowIsCappedAtAMinute() {
        failingCompletedPublication(Duration.ofMinutes(8));

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofSeconds(60)));
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void completedPublicationFailurePastTheWindowKeepsTheSlowCadence() {
        failingCompletedPublication(Duration.ofMinutes(11));

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofHours(6)));
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void aPreparedDispatchFailureKeepsTheSlowCadence() {
        failingDispatch(GradingInferenceState.PREPARED, Duration.ofSeconds(5));

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofHours(6)));
    }

    @Test
    void aNotDispatchedDispatchFailureKeepsTheSlowCadence() {
        failingDispatch(GradingInferenceState.NOT_DISPATCHED, Duration.ofSeconds(5));

        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofHours(6)));
    }

    private void failingCompletedPublication(Duration age) {
        when(snapshot.state()).thenReturn(GradingInferenceState.COMPLETED);
        when(snapshot.attemptStartedAt()).thenReturn(now.minus(age));
        org.mockito.Mockito.doThrow(new IllegalStateException("review pending")).when(feedback).publishAutomatic(id);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> handler.handle(claim))
                .isInstanceOf(IllegalStateException.class);
    }

    private void failingDispatch(GradingInferenceState state, Duration age) {
        when(snapshot.state()).thenReturn(state);
        when(snapshot.attemptStartedAt()).thenReturn(now.minus(age));
        var input = mock(GradingInferenceRequest.class, RETURNS_DEEP_STUBS);
        when(snapshot.request()).thenReturn(input);
        when(input.submission().courseCohortId()).thenReturn("cohort");
        when(store.wireRequest(id)).thenReturn("retained bytes");
        when(store.claim(id)).thenReturn(Optional.of(new LlmGradingInferenceStore.DispatchClaim(token, snapshot)));
        when(peer.post(eq("cohort"), eq(id), any())).thenThrow(new IllegalStateException("connection reset"));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> handler.handle(claim))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aTerminalFailureOfTheIndependentReviewEndsPlanWorkInReviewInsteadOfPollingAFailureThePeerReplays() {
        when(snapshot.state()).thenReturn(GradingInferenceState.COMPLETED);
        when(store.isPlanOperation(id)).thenReturn(true);
        org.mockito.Mockito.doThrow(new ar.edu.utn.frc.tup.p4.assessment.review.domain.exception
                .GradingReviewFailedException("Grading feedback review failed terminally"))
                .when(components).accept(id);

        handler.handle(claim);

        var order = inOrder(components, recovery);
        order.verify(components).reject(id, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE);
        order.verify(recovery).complete(claim, GradingRecoveryAction.NONE, null);
        verify(recovery, never()).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofHours(6)));
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void aFailedReviewSendsTheGradingAgainInsteadOfToReview() {
        when(snapshot.state()).thenReturn(GradingInferenceState.COMPLETED);
        when(store.isPlanOperation(id)).thenReturn(true);
        org.mockito.Mockito.doThrow(new ar.edu.utn.frc.tup.p4.assessment.review.domain.exception
                .GradingReviewFailedException("Grading feedback review failed terminally"))
                .when(components).accept(id);
        when(retries.retryAfterCompleted(id, "REVIEW_FAILED", null)).thenReturn(true);

        handler.handle(claim);

        verify(components, never()).reject(any(), any());
        verify(recovery, never()).complete(any(), any(), any());
    }

    @Test
    void aRejectedFeedbackIsSentBackToTheModelWithItsViolation() {
        when(snapshot.state()).thenReturn(GradingInferenceState.COMPLETED);
        when(store.isPlanOperation(id)).thenReturn(true);
        org.mockito.Mockito.doThrow(new ar.edu.utn.frc.tup.p4.assessment.review.domain.exception
                .GradingPublicationRejectedException("rejected", "PRIVATE_GUIDANCE")).when(components).accept(id);
        when(retries.retryAfterCompleted(id, "FEEDBACK_REJECTED", "review: PRIVATE_GUIDANCE")).thenReturn(true);

        handler.handle(claim);

        verify(components, never()).reject(any(), any());
        verify(recovery, never()).complete(any(), any(), any());
    }

    @Test
    void aTerminalFailureOfTheIndependentReviewOfLegacyWorkStopsTheScheduleWithoutAPlanItem() {
        when(snapshot.state()).thenReturn(GradingInferenceState.COMPLETED);
        when(store.isPlanOperation(id)).thenReturn(false);
        org.mockito.Mockito.doThrow(new ar.edu.utn.frc.tup.p4.assessment.review.domain.exception
                .GradingReviewFailedException("Grading feedback review failed terminally"))
                .when(feedback).publishAutomatic(id);

        handler.handle(claim);

        verify(components, never()).reject(any(), any());
        verify(retries, never()).retryAfterCompleted(any(), any(), any());
        verify(recovery).complete(claim, GradingRecoveryAction.NONE, null);
    }

    @Test
    void rejectedPlanWorkEndsInReviewBeforeItsScheduleIsCleared() {
        when(snapshot.state()).thenReturn(GradingInferenceState.REJECTED);
        when(store.isPlanOperation(id)).thenReturn(true);

        handler.handle(claim);

        var order = inOrder(components, recovery);
        order.verify(components).reject(id, GradingPlanRunService.ReviewReason.INFERENCE_FAILED);
        order.verify(recovery).complete(claim, GradingRecoveryAction.NONE, null);
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void aRejectedDispatchEndsThePlanRunInReviewInsteadOfWaitingForever() {
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED);
        when(snapshot.attemptStartedAt()).thenReturn(now.minusSeconds(5));
        when(store.isPlanOperation(id)).thenReturn(true);
        var input = mock(GradingInferenceRequest.class, RETURNS_DEEP_STUBS);
        when(snapshot.request()).thenReturn(input);
        when(input.submission().attemptId()).thenReturn("attempt");
        when(input.submission().courseCohortId()).thenReturn("cohort");
        when(snapshot.prompt()).thenReturn(new GradingPromptRenderer.RenderedPrompt(
                id, "a".repeat(64), "v1", "system", "{}", "{}"));
        when(store.claim(id)).thenReturn(Optional.of(new LlmGradingInferenceStore.DispatchClaim(token, snapshot)));
        when(store.claimPlanComponent(id)).thenReturn(Optional.of(new LlmGradingInferenceStore.DispatchClaim(token, snapshot)));
        var response = new LlmInferenceTransport.Response(202, "{}", null);
        when(peer.post(eq("cohort"), eq(id), any())).thenReturn(response);
        var failed = new GradingInferencePort.Failed("PROVIDER_ERROR");
        when(store.retainWireRequest(eq(id), any(), any())).thenAnswer(call -> call.getArgument(1));
        when(responses.read(eq(input), eq(id), any(), eq(response))).thenReturn(failed);
        when(store.record(id, token, failed)).thenReturn(snapshot);
        when(snapshot.state()).thenReturn(GradingInferenceState.PREPARED, GradingInferenceState.REJECTED);

        handler.handle(claim);

        var order = inOrder(components, recovery);
        order.verify(components).reject(id, GradingPlanRunService.ReviewReason.INFERENCE_FAILED);
        order.verify(recovery).complete(claim, GradingRecoveryAction.NONE, null);
        verify(peer, never()).get(any(), any());
    }

    @Test
    void cancelledPlanWorkEndsInReviewWithoutAnotherSpend() {
        when(snapshot.state()).thenReturn(GradingInferenceState.CANCELLED);
        when(store.isPlanOperation(id)).thenReturn(true);

        handler.handle(claim);

        verify(components).reject(id, GradingPlanRunService.ReviewReason.INFERENCE_UNAVAILABLE);
        verify(recovery).complete(claim, GradingRecoveryAction.NONE, null);
        verify(peer, never()).post(any(), any(), any());
    }

    @Test
    void aDefinitiveSafetyRejectionOfPlanWorkEndsInReviewInsteadOfBeingDeferred() {
        when(snapshot.state()).thenReturn(GradingInferenceState.COMPLETED);
        when(store.isPlanOperation(id)).thenReturn(true);
        org.mockito.Mockito.doThrow(new ar.edu.utn.frc.tup.p4.assessment.review.domain.exception
                .GradingPublicationRejectedException("rejected")).when(components).accept(id);

        handler.handle(claim);

        var order = inOrder(components, recovery);
        order.verify(components).reject(id, GradingPlanRunService.ReviewReason.PUBLICATION_SAFETY_REJECTED);
        order.verify(recovery).complete(claim, GradingRecoveryAction.NONE, null);
    }

    @Test
    void aDefinitiveSafetyRejectionOfLegacyWorkStopsTheScheduleWithoutAPlanItem() {
        when(snapshot.state()).thenReturn(GradingInferenceState.COMPLETED);
        when(store.isPlanOperation(id)).thenReturn(false);
        org.mockito.Mockito.doThrow(new ar.edu.utn.frc.tup.p4.assessment.review.domain.exception
                .GradingPublicationRejectedException("rejected")).when(feedback).publishAutomatic(id);

        handler.handle(claim);

        verify(components, never()).reject(any(), any());
        verify(recovery).complete(claim, GradingRecoveryAction.NONE, null);
    }

    @Test
    void aTransientPlanAcceptanceFailureStaysScheduled() {
        when(snapshot.state()).thenReturn(GradingInferenceState.COMPLETED);
        when(store.isPlanOperation(id)).thenReturn(true);
        org.mockito.Mockito.doThrow(new ar.edu.utn.frc.tup.p4.assessment.review.domain.exception
                .CodeReviewConflictException("unavailable")).when(components).accept(id);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> handler.handle(claim))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewConflictException.class);

        verify(components, never()).reject(any(), any());
        verify(recovery).complete(claim, GradingRecoveryAction.RECONCILE, now.plus(Duration.ofHours(6)));
    }

    @Test
    void rejectedLegacyWorkOnlyStopsSpendingBecauseItHasNoPlanItem() {
        when(snapshot.state()).thenReturn(GradingInferenceState.REJECTED);
        when(store.isPlanOperation(id)).thenReturn(false);

        handler.handle(claim);

        verify(components, never()).reject(any(), any());
        verify(recovery).complete(claim, GradingRecoveryAction.NONE, null);
    }
}
