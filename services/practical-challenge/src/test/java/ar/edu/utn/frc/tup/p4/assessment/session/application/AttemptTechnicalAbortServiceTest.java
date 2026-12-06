package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptAbortFenceEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeStore;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptAbortRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptAbortResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.support.MutableClock;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AttemptTechnicalAbortServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-02T12:00:00Z");
    private static final String ATTEMPT = "attempt-1";
    private static final String KEY = "abort-key";
    private static final UUID ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final SessionStore sessions = mock(SessionStore.class);
    private final PairingCodeStore codes = mock(PairingCodeStore.class);
    private final SessionEvents events = mock(SessionEvents.class);
    private final AttemptClosePort closes = mock(AttemptClosePort.class);
    private final AttemptIdentityFenceService identityFence = mock(AttemptIdentityFenceService.class);
    private final MutableClock clock = new MutableClock(NOW);
    private final AttemptTechnicalAbortService service = new AttemptTechnicalAbortService(attempts, sessions, codes,
            events, closes, identityFence, clock);

    private AttemptEntity attempt;

    @BeforeEach
    void setUp() {
        attempt = AttemptEntity.builder().id(ATTEMPT).studentId("student-1").organizationId(UUID.randomUUID())
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").courseId("course")
                        .build())
                .provisioningStatus(ProvisioningStatus.PROVISIONING).creationDatetime(NOW.minusSeconds(30))
                .provisioningErrorCode("SERVICE_UNAVAILABLE")
                .build();
        attempt.recordRepositoryName("challenge-12345678-1", 1);
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(attempts.saveAndFlush(attempt)).thenReturn(attempt);
        when(closes.closeOf(attempt)).thenReturn(Optional.empty());
        when(codes.invalidateLive(eq(ATTEMPT), any())).thenReturn(1);
        when(identityFence.inTransaction(any())).thenAnswer(invocation ->
                ((Supplier<?>) invocation.getArgument(0)).get());
    }

    private AttemptAbortRequest request(String key, String reason) {
        return new AttemptAbortRequest(ATTEMPT, key, reason, "detail");
    }

    @Test
    void abortsOnceRevokesTheSessionAndCodeAndEnqueuesCleanup() {
        AssessmentSessionEntity session = AssessmentSessionEntity.builder().id(UUID.randomUUID())
                .attemptId(ATTEMPT).studentId("student-1").activeAttemptId(ATTEMPT).state(SessionState.ACTIVE)
                .liveness(SessionLiveness.ONLINE).tokenExpiresAt(NOW.plusSeconds(600))
                .lastSignalAt(NOW.minusSeconds(5)).createdAt(NOW.minusSeconds(60)).build();
        when(sessions.lockActive(ATTEMPT)).thenReturn(Optional.of(session));

        AttemptAbortResponse response = service.abort(ATTEMPT, request(KEY, "PREPARATION_TIMEOUT"));

        assertThat(response.status()).isEqualTo("ABORTED");
        assertThat(response.revokedSessions()).isEqualTo(1);
        assertThat(response.revokedPairingCodes()).isEqualTo(1);
        assertThat(response.cleanupState()).isEqualTo(AttemptEntity.CLEANUP_PENDING);
        assertThat(response.cleanupConfirmed()).isFalse();
        assertThat(attempt.isTechnicallyAborted()).isTrue();
        assertThat(attempt.getProvisioningStatus()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(attempt.getProvisioningErrorCode()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(session.getState()).isEqualTo(SessionState.REVOKED);
        assertThat(session.getEndReason()).isEqualTo(SessionEndReason.TECHNICAL_ABORT);
        verify(events).appendAfterCommit(eq(session.getId()), any(), any());
    }

    @Test
    void replaysTheSameAbortWithoutTouchingAnythingElse() {
        service.abort(ATTEMPT, request(KEY, "PROVIDER_TERMINAL_FAILURE"));
        AttemptAbortResponse replay = service.abort(ATTEMPT, request(KEY, "PROVIDER_TERMINAL_FAILURE"));

        assertThat(replay.alreadyAborted()).isTrue();
        assertThat(replay.revokedSessions()).isZero();
        assertThat(replay.revokedPairingCodes()).isZero();
    }

    @Test
    void refusesToAbortAnAlreadyActivatedAttempt() {
        attempt.applyActivation("activation-key", NOW.minusSeconds(1), NOW.minusSeconds(1), null, null);

        assertThatThrownBy(() -> service.abort(ATTEMPT, request(KEY, "PREPARATION_TIMEOUT")))
                .isInstanceOf(AttemptTechnicalAbortService.AlreadyActivated.class);
    }

    @Test
    void anInlineAttemptWithoutRepositoryNeedsNoCleanup() {
        AttemptEntity inline = AttemptEntity.builder().id("inline").studentId("student-1")
                .organizationId(UUID.randomUUID())
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge").courseId("course").build())
                .provisioningStatus(ProvisioningStatus.READY).creationDatetime(NOW.minusSeconds(30)).build();
        when(attempts.findByIdForUpdate("inline")).thenReturn(Optional.of(inline));
        when(closes.closeOf(inline)).thenReturn(Optional.empty());

        AttemptAbortResponse response = service.abort("inline",
                new AttemptAbortRequest("inline", KEY, "ACTIVATION_REFUSED", null));

        assertThat(response.cleanupState()).isEqualTo(AttemptEntity.CLEANUP_NOT_REQUIRED);
        assertThat(response.cleanupConfirmed()).isTrue();
    }

    @Test
    void anAbsentAbortIsDurablyFencedBeforeItIsAcknowledged() {
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.empty());
        when(identityFence.callerOrganization()).thenReturn(Optional.of(ORGANIZATION));
        AttemptAbortFenceEntity fence = fence(AttemptAbortFenceEntity.ABORTED, null);
        when(identityFence.lock(ORGANIZATION, ATTEMPT)).thenReturn(fence);
        when(identityFence.save(fence)).thenReturn(fence);

        AttemptAbortResponse response = service.abort(ATTEMPT, request(KEY, "PROVIDER_TERMINAL_FAILURE"));

        assertThat(response.status()).isEqualTo("ABORTED");
        assertThat(response.attemptId()).isEqualTo(ATTEMPT);
        assertThat(response.abortKey()).isEqualTo(KEY);
        assertThat(response.alreadyAborted()).isFalse();
        assertThat(response.reason()).isEqualTo("PROVIDER_TERMINAL_FAILURE");
        assertThat(response.cleanupState()).isEqualTo(AttemptEntity.CLEANUP_NOT_REQUIRED);
        assertThat(response.cleanupConfirmed()).isTrue();
        assertThat(response.revokedSessions()).isZero();
        assertThat(response.revokedPairingCodes()).isZero();
        verify(identityFence).ensureFence(ORGANIZATION, ATTEMPT, AttemptAbortFenceEntity.ABORTED);
        verify(identityFence).save(fence);
        verify(attempts, never()).saveAndFlush(any(AttemptEntity.class));
    }

    @Test
    void anAbsentAbortReplayKeepsTheFirstAbortIdentity() {
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.empty());
        when(identityFence.callerOrganization()).thenReturn(Optional.of(ORGANIZATION));
        AttemptAbortFenceEntity fence = AttemptAbortFenceEntity.builder()
                .organizationId(ORGANIZATION).attemptId(ATTEMPT).state(AttemptAbortFenceEntity.ABORTED)
                .abortKey("first-key").reason("PREPARATION_TIMEOUT").abortedAt(NOW)
                .createdAt(NOW.minusSeconds(30)).build();
        when(identityFence.lock(ORGANIZATION, ATTEMPT)).thenReturn(fence);

        AttemptAbortResponse response = service.abort(ATTEMPT, request("second-key", "PROVIDER_TERMINAL_FAILURE"));

        assertThat(response.abortKey()).isEqualTo("first-key");
        assertThat(response.reason()).isEqualTo("PREPARATION_TIMEOUT");
        assertThat(response.alreadyAborted()).isTrue();
        verify(identityFence, never()).save(any());
    }

    @Test
    void anAttemptThatRacedIntoTheFenceIsAbortedInsteadOfAcknowledgedAbsent() {
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.empty(), Optional.of(attempt));
        when(identityFence.callerOrganization()).thenReturn(Optional.of(ORGANIZATION));
        AttemptAbortFenceEntity fence = fence(AttemptAbortFenceEntity.ABORTED, null);
        when(identityFence.lock(ORGANIZATION, ATTEMPT)).thenReturn(fence);

        AttemptAbortResponse response = service.abort(ATTEMPT, request(KEY, "PROVIDER_TERMINAL_FAILURE"));

        assertThat(response.abortKey()).isEqualTo(KEY);
        assertThat(attempt.isTechnicallyAborted()).isTrue();
        assertThat(response.cleanupState()).isEqualTo(AttemptEntity.CLEANUP_PENDING);
        verify(identityFence, never()).save(any());
    }

    @Test
    void anUnknownAttemptWithoutAnAuthenticatedServiceOrganizationStaysNotFound() {
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.empty());
        when(identityFence.callerOrganization()).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.abort(ATTEMPT, request(KEY, "PROVIDER_TERMINAL_FAILURE")))
                .isInstanceOf(AttemptNotFoundException.class);
        verify(identityFence, never()).ensureFence(any(), any(), any());
    }

    @Test
    void rejectsAnAbortWhoseBodyAttemptDoesNotMatchThePath() {
        assertThatThrownBy(() -> service.abort(ATTEMPT,
                new AttemptAbortRequest("another-attempt", KEY, "PREPARATION_TIMEOUT", null)))
                .isInstanceOf(AttemptTechnicalAbortService.InvalidAbort.class);
        verify(attempts, never()).findByIdForUpdate(any());
    }

    @Test
    void confirmsTheEchoOfAnAbortPracticalRecordedForTheDesktopWaitLifetime() {
        String reason = AttemptTechnicalAbortService.DESKTOP_WAIT_LIFETIME_EXPIRED;
        UUID engineAttemptId = UUID.fromString("82c3c07b-4f19-477c-8745-b86e9f6baca9");
        AttemptEntity ready = readyAttempt(engineAttemptId.toString());
        service.abortExpired(ready.getId(), reason, "desktop-wait-lifetime-expired");
        // The Motor derives the abort key exactly like this from its UUID attempt id.
        String engineKey = UUID.nameUUIDFromBytes((engineAttemptId + ":" + reason)
                .getBytes(StandardCharsets.UTF_8)).toString();

        AttemptAbortResponse response = service.abort(ready.getId(),
                new AttemptAbortRequest(ready.getId(), engineKey, reason, null));

        assertThat(response.status()).isEqualTo(AttemptAbortResponse.ABORTED);
        assertThat(response.attemptId()).isEqualTo(ready.getId());
        assertThat(response.abortKey()).isEqualTo(engineKey);
        assertThat(response.alreadyAborted()).isTrue();
        assertThat(response.reason()).isEqualTo(reason);
        assertThat(response.revokedSessions()).isZero();
        assertThat(response.revokedPairingCodes()).isZero();
        assertThat(ready.getTechnicalAbortReason()).isEqualTo(reason);
        verify(attempts).saveAndFlush(ready);
    }

    @Test
    void refusesThePracticalOwnedReasonOnAHealthyAttempt() {
        assertThatThrownBy(() -> service.abort(ATTEMPT,
                request(KEY, AttemptTechnicalAbortService.DESKTOP_WAIT_LIFETIME_EXPIRED)))
                .isInstanceOf(AttemptTechnicalAbortService.InvalidAbort.class)
                .hasMessageStartingWith("reason must be one of");
        assertThat(attempt.isTechnicallyAborted()).isFalse();
        verify(attempts, never()).saveAndFlush(any());
        verify(identityFence, never()).ensureFence(any(), any(), any());
    }

    @Test
    void refusesThePracticalOwnedReasonOnAnAttemptAbortedForAnotherReason() {
        service.abort(ATTEMPT, request(KEY, "PREPARATION_TIMEOUT"));

        assertThatThrownBy(() -> service.abort(ATTEMPT,
                request(KEY, AttemptTechnicalAbortService.DESKTOP_WAIT_LIFETIME_EXPIRED)))
                .isInstanceOf(AttemptTechnicalAbortService.InvalidAbort.class);
        assertThat(attempt.getTechnicalAbortReason()).isEqualTo("PREPARATION_TIMEOUT");
    }

    @Test
    void refusesThePracticalOwnedReasonForAnUnknownAttemptWithoutFencingIt() {
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.empty());
        when(identityFence.callerOrganization()).thenReturn(Optional.of(ORGANIZATION));

        assertThatThrownBy(() -> service.abort(ATTEMPT,
                request(KEY, AttemptTechnicalAbortService.DESKTOP_WAIT_LIFETIME_EXPIRED)))
                .isInstanceOf(AttemptTechnicalAbortService.InvalidAbort.class);
        verify(identityFence, never()).ensureFence(any(), any(), any());
    }

    @Test
    void stillRefusesAnUnknownReasonEvenOnAnAbortedAttempt() {
        service.abortExpired(ATTEMPT, AttemptTechnicalAbortService.DESKTOP_WAIT_LIFETIME_EXPIRED, null);

        assertThatThrownBy(() -> service.abort(ATTEMPT, request(KEY, "NOT_A_REASON")))
                .isInstanceOf(AttemptTechnicalAbortService.InvalidAbort.class)
                .hasMessageStartingWith("reason must be one of");
    }

    private AttemptEntity readyAttempt(String id) {
        AttemptEntity ready = AttemptEntity.builder().id(id).studentId("student-1")
                .organizationId(UUID.randomUUID())
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge").courseId("course").build())
                .provisioningStatus(ProvisioningStatus.READY).creationDatetime(NOW.minusSeconds(1800)).build();
        ready.recordRepositoryName("challenge-82c3c07b-1", 1);
        when(attempts.findByIdForUpdate(id)).thenReturn(Optional.of(ready));
        when(attempts.saveAndFlush(ready)).thenReturn(ready);
        when(closes.closeOf(ready)).thenReturn(Optional.empty());
        return ready;
    }

    private static AttemptAbortFenceEntity fence(String state, String key) {
        return AttemptAbortFenceEntity.builder().organizationId(ORGANIZATION).attemptId(ATTEMPT).state(state)
                .abortKey(key).createdAt(NOW.minusSeconds(30)).build();
    }
}
