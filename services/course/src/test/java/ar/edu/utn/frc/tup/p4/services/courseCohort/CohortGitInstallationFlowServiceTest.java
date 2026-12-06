package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CohortGitInstallationFlow;
import ar.edu.utn.frc.tup.p4.entities.CohortGitInstallationFlowStatus;
import ar.edu.utn.frc.tup.p4.repositories.CohortGitInstallationFlowRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGitInstallationFlowService.Completion;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGitInstallationFlowService.PendingFlow;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGitInstallationFlowService.StartResult;
import ar.edu.utn.frc.tup.p4.services.courseCohort.GitInstallationFlowException.Reason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CohortGitInstallationFlowServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID ACTOR_ID = UUID.randomUUID();
    private static final UUID OTHER_ACTOR_ID = UUID.randomUUID();
    private static final String INSTALLATION_ID = "12345678";

    @Mock
    private CohortGitInstallationFlowRepository repository;

    private GitInstallationStateCodec codec;
    private CohortGitInstallationFlowService service;

    @BeforeEach
    void setUp() {
        codec = new GitInstallationStateCodec();
        service = new CohortGitInstallationFlowService(repository, codec);
    }

    @Test
    void startStoresOnlyTheHashAndReturnsTheRawState() {
        UUID flowId = UUID.randomUUID();
        when(repository.findPendingNonexpired(any(), any())).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(CohortGitInstallationFlow.class))).thenAnswer(invocation -> {
            CohortGitInstallationFlow flow = invocation.getArgument(0);
            return CohortGitInstallationFlow.builder()
                    .id(flowId)
                    .courseCohortId(flow.getCourseCohortId())
                    .actorUserId(flow.getActorUserId())
                    .providerType(flow.getProviderType())
                    .stateHash(flow.getStateHash())
                    .status(flow.getStatus())
                    .expiresAt(flow.getExpiresAt())
                    .createdDatetime(flow.getCreatedDatetime())
                    .lastUpdatedDatetime(flow.getLastUpdatedDatetime())
                    .build();
        });

        StartResult result = service.start(COHORT_ID, ACTOR_ID);

        ArgumentCaptor<CohortGitInstallationFlow> captor =
                ArgumentCaptor.forClass(CohortGitInstallationFlow.class);
        verify(repository).cancelExpiredPendingByCohort(any(), any());
        verify(repository).saveAndFlush(captor.capture());
        CohortGitInstallationFlow saved = captor.getValue();

        assertThat(result.flowId()).isEqualTo(flowId);
        assertThat(result.state()).hasSize(GitInstallationStateCodec.STATE_LENGTH);
        assertThat(result.expiresAt()).isAfter(Instant.now());
        assertThat(saved.getCourseCohortId()).isEqualTo(COHORT_ID);
        assertThat(saved.getActorUserId()).isEqualTo(ACTOR_ID);
        assertThat(saved.getProviderType()).isEqualTo(CohortGitInstallationFlowService.PROVIDER_TYPE);
        assertThat(saved.getStatus()).isEqualTo(CohortGitInstallationFlowStatus.PENDING);
        assertThat(saved.getStateHash()).isEqualTo(codec.hash(result.state()));
        assertThat(saved.getStateHash()).isNotEqualTo(result.state());
        assertThat(saved.getConsumedAt()).isNull();
    }

    @Test
    void startRejectsMissingIdentifiers() {
        assertThatThrownBy(() -> service.start(null, ACTOR_ID))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.start(COHORT_ID, null))
                .isInstanceOf(IllegalArgumentException.class);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void startRejectsANonexpiredPendingFlowWithoutCancellingIt() {
        String state = codec.newState();
        CohortGitInstallationFlow pending = flow(state, CohortGitInstallationFlowStatus.PENDING,
                Instant.now().plusSeconds(60));
        when(repository.findPendingNonexpired(any(), any())).thenReturn(Optional.of(pending));

        assertFailure(() -> service.start(COHORT_ID, OTHER_ACTOR_ID), Reason.PENDING_FLOW_EXISTS);

        verify(repository, never()).saveAndFlush(any());
        verify(repository, never()).cancelIfPendingAndNotExpired(any(), any(), any());
    }

    @Test
    void startMapsTheConcurrentUniqueIndexRaceToTheSameControlledFailure() {
        when(repository.findPendingNonexpired(any(), any())).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(CohortGitInstallationFlow.class)))
                .thenThrow(new DataIntegrityViolationException("uq_cohort_git_installation_flow_pending"));

        assertFailure(() -> service.start(COHORT_ID, ACTOR_ID), Reason.PENDING_FLOW_EXISTS);
    }

    @Test
    void requirePendingReturnsTheIdentityWithoutConsumingTheFlow() {
        String state = codec.newState();
        CohortGitInstallationFlow flow = pendingFlow(state, Instant.now().plusSeconds(60));
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.of(flow));

        PendingFlow pending = service.requirePending(state);

        assertThat(pending.flowId()).isEqualTo(flow.getId());
        assertThat(pending.courseCohortId()).isEqualTo(COHORT_ID);
        assertThat(pending.actorUserId()).isEqualTo(ACTOR_ID);
        assertThat(pending.providerType()).isEqualTo(CohortGitInstallationFlowService.PROVIDER_TYPE);
        verify(repository, never()).consumeIfPendingAndNotExpired(any(), any(), any());
        verify(repository, never()).cancelIfPendingAndNotExpiredById(any(), any());
    }

    @Test
    void requirePendingRejectsMalformedStateWithoutTouchingTheDatabase() {
        assertFailure(() -> service.requirePending("short"), Reason.UNKNOWN_STATE);

        verify(repository, never()).findByStateHash(anyString());
    }

    @Test
    void requirePendingRejectsUnknownState() {
        String state = codec.newState();
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.empty());

        assertFailure(() -> service.requirePending(state), Reason.UNKNOWN_STATE);

        verify(repository, never()).consumeIfPendingAndNotExpired(any(), any(), any());
    }

    @Test
    void requirePendingRejectsExpiredStateWithoutConsumingIt() {
        String state = codec.newState();
        CohortGitInstallationFlow flow = pendingFlow(state, Instant.now().minusSeconds(1));
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.of(flow));

        assertFailure(() -> service.requirePending(state), Reason.EXPIRED);

        verify(repository, never()).consumeIfPendingAndNotExpired(any(), any(), any());
    }

    @Test
    void requirePendingRejectsConsumedState() {
        String state = codec.newState();
        CohortGitInstallationFlow flow = flow(state, CohortGitInstallationFlowStatus.CONSUMED,
                Instant.now().plusSeconds(60));
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.of(flow));

        assertFailure(() -> service.requirePending(state), Reason.ALREADY_CONSUMED);
    }

    @Test
    void requirePendingRejectsCancelledState() {
        String state = codec.newState();
        CohortGitInstallationFlow flow = flow(state, CohortGitInstallationFlowStatus.CANCELLED,
                Instant.now().plusSeconds(60));
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.of(flow));

        assertFailure(() -> service.requirePending(state), Reason.CANCELLED);
    }

    @Test
    void completeRejectsMalformedStateWithoutTouchingTheDatabase() {
        assertFailure(() -> service.complete("short", INSTALLATION_ID), Reason.UNKNOWN_STATE);

        verify(repository, never()).findByStateHash(anyString());
    }

    @Test
    void completeRejectsBlankInstallationWithoutConsuming() {
        String state = codec.newState();

        assertFailure(() -> service.complete(state, "  "), Reason.INVALID_INSTALLATION);

        verify(repository, never()).consumeIfPendingAndNotExpired(any(), any(), any());
    }

    @Test
    void completeRejectsUnknownState() {
        String state = codec.newState();
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.empty());

        assertFailure(() -> service.complete(state, INSTALLATION_ID), Reason.UNKNOWN_STATE);
    }

    @Test
    void completeRejectsExpiredState() {
        String state = codec.newState();
        CohortGitInstallationFlow flow = pendingFlow(state, Instant.now().minusSeconds(1));
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.of(flow));

        assertFailure(() -> service.complete(state, INSTALLATION_ID), Reason.EXPIRED);

        verify(repository, never()).consumeIfPendingAndNotExpired(any(), any(), any());
    }

    @Test
    void completeRejectsAlreadyConsumedState() {
        String state = codec.newState();
        CohortGitInstallationFlow flow = flow(state, CohortGitInstallationFlowStatus.CONSUMED,
                Instant.now().plusSeconds(60));
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.of(flow));

        assertFailure(() -> service.complete(state, INSTALLATION_ID), Reason.ALREADY_CONSUMED);
    }

    @Test
    void completeRejectsCancelledState() {
        String state = codec.newState();
        CohortGitInstallationFlow flow = flow(state, CohortGitInstallationFlowStatus.CANCELLED,
                Instant.now().plusSeconds(60));
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.of(flow));

        assertFailure(() -> service.complete(state, INSTALLATION_ID), Reason.CANCELLED);
    }

    @Test
    void completeConsumesOnceAndDerivesIdentityFromTheStoredFlow() {
        String state = codec.newState();
        CohortGitInstallationFlow flow = pendingFlow(state, Instant.now().plusSeconds(60));
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.of(flow));
        when(repository.consumeIfPendingAndNotExpired(any(), any(), any())).thenReturn(1);

        Completion result = service.complete(state, " " + INSTALLATION_ID + " ");

        assertThat(result.flowId()).isEqualTo(flow.getId());
        assertThat(result.courseCohortId()).isEqualTo(COHORT_ID);
        assertThat(result.actorUserId()).isEqualTo(ACTOR_ID);
        assertThat(result.providerType()).isEqualTo(CohortGitInstallationFlowService.PROVIDER_TYPE);
        assertThat(result.installationId()).isEqualTo(INSTALLATION_ID);
        verify(repository).consumeIfPendingAndNotExpired(any(), any(), any());
    }

    @Test
    void completeRejectsAConcurrentReplayWhenTheAtomicUpdateLoses() {
        String state = codec.newState();
        CohortGitInstallationFlow flow = pendingFlow(state, Instant.now().plusSeconds(60));
        CohortGitInstallationFlow consumed = flow(state, CohortGitInstallationFlowStatus.CONSUMED,
                Instant.now().plusSeconds(60));
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.of(flow));
        when(repository.consumeIfPendingAndNotExpired(any(), any(), any())).thenReturn(0);
        when(repository.findById(flow.getId())).thenReturn(Optional.of(consumed));

        assertFailure(() -> service.complete(state, INSTALLATION_ID), Reason.ALREADY_CONSUMED);
    }

    @Test
    void cancelForCallbackAtomicallyCancelsThePendingFlow() {
        String state = codec.newState();
        CohortGitInstallationFlow flow = pendingFlow(state, Instant.now().plusSeconds(60));
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.of(flow));
        when(repository.cancelIfPendingAndNotExpiredById(any(), any())).thenReturn(1);

        assertThatCode(() -> service.cancelForCallback(state)).doesNotThrowAnyException();

        verify(repository).cancelIfPendingAndNotExpiredById(any(), any());
    }

    @Test
    void cancelForCallbackRejectsMalformedAndUnknownStates() {
        assertFailure(() -> service.cancelForCallback("short"), Reason.UNKNOWN_STATE);

        String state = codec.newState();
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.empty());

        assertFailure(() -> service.cancelForCallback(state), Reason.UNKNOWN_STATE);
        verify(repository, never()).cancelIfPendingAndNotExpiredById(any(), any());
    }

    @Test
    void cancelForCallbackRejectsAFlowThatIsNoLongerUsable() {
        String state = codec.newState();
        CohortGitInstallationFlow consumed = flow(state, CohortGitInstallationFlowStatus.CONSUMED,
                Instant.now().plusSeconds(60));
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.of(consumed));
        when(repository.cancelIfPendingAndNotExpiredById(eq(consumed.getId()), any())).thenReturn(0);
        when(repository.findById(consumed.getId())).thenReturn(Optional.of(consumed));

        assertFailure(() -> service.cancelForCallback(state), Reason.ALREADY_CONSUMED);
    }

    @Test
    void cancelMarksTheFlowCancelled() {
        String state = codec.newState();
        CohortGitInstallationFlow flow = pendingFlow(state, Instant.now().plusSeconds(60));
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.of(flow));
        when(repository.cancelIfPendingAndNotExpired(any(), any(), any())).thenReturn(1);

        assertThatCode(() -> service.cancel(state, ACTOR_ID)).doesNotThrowAnyException();

        verify(repository).cancelIfPendingAndNotExpired(any(), any(), any());
    }

    @Test
    void cancelIsIdempotentForTheSameActor() {
        String state = codec.newState();
        CohortGitInstallationFlow flow = flow(state, CohortGitInstallationFlowStatus.CANCELLED,
                Instant.now().plusSeconds(60));
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.of(flow));

        assertThatCode(() -> service.cancel(state, ACTOR_ID)).doesNotThrowAnyException();

        verify(repository, never()).cancelIfPendingAndNotExpired(any(), any(), any());
    }

    @Test
    void cancelRejectsAnotherActor() {
        String state = codec.newState();
        CohortGitInstallationFlow flow = pendingFlow(state, Instant.now().plusSeconds(60));
        when(repository.findByStateHash(codec.hash(state))).thenReturn(Optional.of(flow));

        assertFailure(() -> service.cancel(state, OTHER_ACTOR_ID), Reason.ACTOR_MISMATCH);

        verify(repository, never()).cancelIfPendingAndNotExpired(any(), any(), any());
    }

    @Test
    void cancelRejectsConsumedOrExpiredFlows() {
        String consumedState = codec.newState();
        CohortGitInstallationFlow consumed = flow(consumedState, CohortGitInstallationFlowStatus.CONSUMED,
                Instant.now().plusSeconds(60));
        when(repository.findByStateHash(codec.hash(consumedState))).thenReturn(Optional.of(consumed));

        String expiredState = codec.newState();
        CohortGitInstallationFlow expired = pendingFlow(expiredState, Instant.now().minusSeconds(1));
        when(repository.findByStateHash(codec.hash(expiredState))).thenReturn(Optional.of(expired));

        assertFailure(() -> service.cancel(consumedState, ACTOR_ID), Reason.ALREADY_CONSUMED);
        assertFailure(() -> service.cancel(expiredState, ACTOR_ID), Reason.EXPIRED);
    }

    private CohortGitInstallationFlow pendingFlow(String state, Instant expiresAt) {
        return flow(state, CohortGitInstallationFlowStatus.PENDING, expiresAt);
    }

    private CohortGitInstallationFlow flow(String state, CohortGitInstallationFlowStatus status,
                                           Instant expiresAt) {
        UUID flowId = UUID.randomUUID();
        return CohortGitInstallationFlow.builder()
                .id(flowId)
                .courseCohortId(COHORT_ID)
                .actorUserId(ACTOR_ID)
                .providerType(CohortGitInstallationFlowService.PROVIDER_TYPE)
                .stateHash(codec.hash(state))
                .status(status)
                .expiresAt(expiresAt)
                .createdDatetime(Instant.now())
                .lastUpdatedDatetime(Instant.now())
                .build();
    }

    private void assertFailure(org.assertj.core.api.ThrowableAssert.ThrowingCallable callable,
                               Reason reason) {
        assertThatThrownBy(callable)
                .isInstanceOf(GitInstallationFlowException.class)
                .satisfies(exception -> assertThat(((GitInstallationFlowException) exception).getReason())
                        .isEqualTo(reason));
    }
}
