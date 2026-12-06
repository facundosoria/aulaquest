package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineEntity;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RefactoringBaselineServiceSweepTest {

    private static final String CHALLENGE_ID = "challenge-1";
    private static final String TEMPLATE = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);

    @Mock
    private RefactoringBaselineRepository baselines;
    @Mock
    private PracticalChallengeJpaRepository challenges;
    @Mock
    private ObjectProvider<RefactoringBaselineRunner> runners;
    @Mock
    private WorkspaceService workspace;
    @Mock
    private ApplicationEventPublisher events;
    @Mock
    private PlatformTransactionManager transactionManager;

    private RefactoringBaselineService service;

    @BeforeEach
    void setUp() {
        service = new RefactoringBaselineService(baselines, challenges, runners, workspace,
                new RefactoringAnalyzer(new StaticAnalyzerRegistry()), events, transactionManager,
                new ChallengeAccessPolicy(new RequestTeachingMemberships(mock(TeachingMembershipPort.class))));
    }

    @Test
    void aFreshInFlightRunIsNotRecoveredOrExpired() {
        RefactoringBaselineEntity run = inFlight(Instant.now());
        when(baselines.findAllByStatusAndSandboxExecutionIdIsNullAndRequestedAtBefore(any(), any(), any()))
                .thenReturn(List.of());
        when(baselines.findAllByStatusAndSandboxExecutionIdIsNotNull(any(), any())).thenReturn(List.of(run));

        service.sweep();

        verify(baselines, never()).claimRecovery(any(), any(), any(), any());
        verify(baselines, never()).findById(any());
        assertThat(run.getStatus()).isEqualTo(BaselineStatus.PENDING);
    }

    @Test
    void anOldInFlightRunIsRecoveredAndExpiredThroughAFreshRead() {
        RefactoringBaselineEntity run = inFlight(Instant.now().minusSeconds(3600));
        RefactoringBaselineEntity reread = inFlight(Instant.now().minusSeconds(3600));
        when(baselines.findAllByStatusAndSandboxExecutionIdIsNullAndRequestedAtBefore(any(), any(), any()))
                .thenReturn(List.of());
        when(baselines.findAllByStatusAndSandboxExecutionIdIsNotNull(any(), any())).thenReturn(List.of(run));
        when(baselines.claimRecovery(any(), eq(BaselineStatus.PENDING), any(), any())).thenReturn(1);
        when(baselines.findById(run.getId())).thenReturn(Optional.of(reread));

        service.sweep();

        verify(events).publishEvent(any(RefactoringBaselineRecoveryRequested.class));
        assertThat(reread.getStatus()).isEqualTo(BaselineStatus.FAILED);
        assertThat(run.getStatus()).isEqualTo(BaselineStatus.PENDING);
    }

    @Test
    void aRecoveryFailureDoesNotAbortTheSweepOrTheExpiry() {
        RefactoringBaselineEntity run = inFlight(Instant.now().minusSeconds(3600));
        RefactoringBaselineEntity reread = inFlight(Instant.now().minusSeconds(3600));
        when(baselines.findAllByStatusAndSandboxExecutionIdIsNullAndRequestedAtBefore(any(), any(), any()))
                .thenReturn(List.of());
        when(baselines.findAllByStatusAndSandboxExecutionIdIsNotNull(any(), any())).thenReturn(List.of(run));
        when(baselines.claimRecovery(any(), eq(BaselineStatus.PENDING), any(), any())).thenReturn(1);
        when(baselines.findById(run.getId())).thenReturn(Optional.of(reread));
        doThrow(new IllegalStateException("sandbox down")).when(events).publishEvent(any());

        service.sweep();

        assertThat(reread.getStatus()).isEqualTo(BaselineStatus.FAILED);
    }

    @Test
    void anUnconfirmedDispatchIsExpiredThroughAFreshRead() {
        Instant requestedAt = Instant.now().minusSeconds(3600);
        RefactoringBaselineEntity run = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS, requestedAt);
        RefactoringBaselineEntity reread = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS,
                requestedAt);
        when(baselines.findAllByStatusAndSandboxExecutionIdIsNullAndRequestedAtBefore(any(), any(), any()))
                .thenReturn(List.of(run));
        when(baselines.findAllByStatusAndSandboxExecutionIdIsNotNull(any(), any())).thenReturn(List.of());
        when(baselines.findById(run.getId())).thenReturn(Optional.of(reread));

        service.sweep();

        assertThat(reread.getStatus()).isEqualTo(BaselineStatus.FAILED);
        verify(baselines, never()).claimRecovery(any(), any(), any(), any());
    }

    @Test
    void oneFailingExpiryDoesNotAbortTheNextRow() {
        Instant old = Instant.now().minusSeconds(3600);
        RefactoringBaselineEntity first = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS, old);
        RefactoringBaselineEntity second = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS, old);
        RefactoringBaselineEntity secondReread = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS, old);
        when(baselines.findAllByStatusAndSandboxExecutionIdIsNullAndRequestedAtBefore(any(), any(), any()))
                .thenReturn(List.of(first, second));
        when(baselines.findAllByStatusAndSandboxExecutionIdIsNotNull(any(), any())).thenReturn(List.of());
        when(baselines.findById(first.getId())).thenThrow(new IllegalStateException("db down"));
        when(baselines.findById(second.getId())).thenReturn(Optional.of(secondReread));

        service.sweep();

        assertThat(secondReread.getStatus()).isEqualTo(BaselineStatus.FAILED);
    }

    @Test
    void aFailureByExecutionIdCompletesThePendingRun() {
        RefactoringBaselineEntity run = inFlight(Instant.now());
        when(baselines.findBySandboxExecutionId("exec-1")).thenReturn(Optional.of(run));

        service.recordFailureByExecutionId("exec-1", "timeout");

        assertThat(run.getStatus()).isEqualTo(BaselineStatus.FAILED);
    }

    @Test
    void aNullFailureIdIsIgnored() {
        service.recordFailure(null, "timeout");

        verify(baselines, never()).findById(any());
    }

    private static RefactoringBaselineEntity inFlight(Instant requestedAt) {
        RefactoringBaselineEntity run = RefactoringBaselineEntity.pending(CHALLENGE_ID, TEMPLATE, TESTS, requestedAt);
        run.recordExecutionId("exec-1");
        return run;
    }
}
