package ar.edu.utn.frc.tup.p4.assessment.retest.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.application.PlanRegradeProfiles;
import ar.edu.utn.frc.tup.p4.assessment.regrade.application.RegradeInputs;
import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeConflictException;
import ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure.RetestSandboxDispatcher;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.EngineCorrectionWriter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Giving the first grade to an attempt that has none: the code goes to the sandbox first, under its own identity,
 * and only then is the partial correction stored with the id of that execution, so nothing is left for the sweeper
 * to send again with the pinned content of the first dispatch.
 */
class FirstGradeStarterTest {

    private static final String ATTEMPT = "attempt-1";
    private static final UUID ITEM = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID CORRECTION = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final RegradeInputs inputs = mock(RegradeInputs.class);
    private final EngineService engine = mock(EngineService.class);
    private final EngineCorrectionWriter writer = mock(EngineCorrectionWriter.class);
    private final RetestSandboxDispatcher dispatcher = mock(RetestSandboxDispatcher.class);
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
    private final EvaluationProfile profile = mock(EvaluationProfile.class);
    private final EngineResult partial = EngineResult.builder().build();
    private FirstGradeStarter starter;
    private AttemptEntity attempt;
    private List<SourceFile> files;

    @BeforeEach
    void theAttemptWasDeliveredAndIsPinnedToARubric() {
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        starter = new FirstGradeStarter(attempts, inputs, engine, writer, dispatcher,
                new TransactionTemplate(transactionManager));
        attempt = AttemptEntity.builder().id(ATTEMPT).build();
        attempt.recordSubmission("c".repeat(40));
        files = List.of(SourceFile.builder().path("A.java").content("class A {}").build());
        when(attempts.findByIdWithEvaluationContext(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(inputs.profile(attempt)).thenReturn(profile);
        when(inputs.files(ATTEMPT)).thenReturn(files);
        when(dispatcher.dispatch(attempt, ITEM.toString(), profile)).thenReturn("exec-1");
        when(engine.evaluateStatic(files, profile)).thenReturn(partial);
        EngineCorrectionEntity saved = mock(EngineCorrectionEntity.class);
        when(saved.getId()).thenReturn(CORRECTION);
        when(writer.save(attempt, profile, partial)).thenReturn(saved);
    }

    @Test
    void theCodeIsSentBeforeTheCorrectionIsStoredAndTheExecutionIsRecordedOnIt() {
        assertThat(starter.start(ATTEMPT, ITEM)).isEqualTo(CORRECTION);

        InOrder order = inOrder(dispatcher, writer);
        order.verify(dispatcher).dispatch(attempt, ITEM.toString(), profile);
        order.verify(writer).save(attempt, profile, partial);
        order.verify(writer).recordSandboxExecutionId(CORRECTION, "exec-1");
    }

    @Test
    void aPlanAttemptRunsWithTheProfileOfItsPlanInsteadOfAPinnedRubric() {
        PlanRegradeProfiles plans = mock(PlanRegradeProfiles.class);
        when(plans.forPlanAttempt(attempt)).thenReturn(Optional.of(profile));
        FirstGradeStarter planStarter = new FirstGradeStarter(attempts, inputs, engine, writer, dispatcher, plans,
                new TransactionTemplate(transactionManager));
        when(inputs.profile(attempt)).thenThrow(new IllegalStateException("no pinned rubric"));

        assertThat(planStarter.start(ATTEMPT, ITEM)).isEqualTo(CORRECTION);

        verify(dispatcher).dispatch(attempt, ITEM.toString(), profile);
        verify(inputs, never()).profile(attempt);
    }

    @Test
    void ifTheSandboxRefusesNothingIsStoredForTheSweeperToSendAgain() {
        when(dispatcher.dispatch(attempt, ITEM.toString(), profile)).thenThrow(new IllegalStateException("down"));

        assertThatThrownBy(() -> starter.start(ATTEMPT, ITEM)).isInstanceOf(IllegalStateException.class);

        verify(writer, never()).save(any(), any(), any());
    }

    @Test
    void anAttemptWithoutADeliveredCommitCannotBeGraded() {
        AttemptEntity notDelivered = AttemptEntity.builder().id(ATTEMPT).build();
        when(attempts.findByIdWithEvaluationContext(ATTEMPT)).thenReturn(Optional.of(notDelivered));

        assertThatThrownBy(() -> starter.start(ATTEMPT, ITEM)).isInstanceOf(RegradeConflictException.class);

        verifyNoInteractions(dispatcher, writer);
    }

    @Test
    void aChallengeThatPinsItsOwnBaselinesIsRefusedBeforeAnythingIsSent() {
        when(inputs.references(attempt)).thenReturn(new BugFixEvaluationReferences("t".repeat(40), "u".repeat(40),
                UUID.randomUUID().toString()));

        assertThatThrownBy(() -> starter.start(ATTEMPT, ITEM)).isInstanceOf(RegradeConflictException.class);

        verifyNoInteractions(dispatcher, writer);
    }

    @Test
    void anUnknownAttemptIsAnError() {
        when(attempts.findByIdWithEvaluationContext(ATTEMPT)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> starter.start(ATTEMPT, ITEM)).isInstanceOf(IllegalStateException.class);
    }
}
