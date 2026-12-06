package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingDispatchPolicy.Action;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RepositoryGradingRouteTriggerTest {
    private static final java.time.Instant NOW = java.time.Instant.parse("2026-10-24T10:00:00Z");
    private final ExecutionJpaRepository executions = mock(ExecutionJpaRepository.class);
    private final EngineCorrectionJpaRepository corrections = mock(EngineCorrectionJpaRepository.class);
    private final RepositoryGradingRouter router = mock(RepositoryGradingRouter.class);
    private final GradingPlanRunService plans = mock(GradingPlanRunService.class);
    private final GradingPlanCompilationClosure compilationFailures = mock(GradingPlanCompilationClosure.class);
    private final RepositoryGradingRouteTrigger trigger = new RepositoryGradingRouteTrigger(executions, corrections, router,
            plans, compilationFailures, java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC));

    @Test
    void aPinnedPlanAttemptWhoseDeliveryDoesNotCompileClosesWithoutAllocatingARunNorRoutingLegacy() {
        var execution = execution(GradingEvaluator.LLM);
        when(executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc("run")).thenReturn(List.of(execution));
        var correction = EngineCorrectionEntity.builder().status(EngineCorrectionStatus.NO_COMPILE).build();
        correction.exposeCompilationFailure();
        when(corrections.findByExecutionId(execution.getId())).thenReturn(Optional.of(correction));
        when(plans.includes("attempt")).thenReturn(true);

        assertThat(trigger.afterInternalCorrection("run")).isEqualTo(Action.PLAN_COMPILATION_FAILED);

        verify(compilationFailures).close("attempt", execution.getId());
        verify(plans, never()).start(any(), any(), any());
        verifyNoInteractions(router);
    }

    @Test
    void aCompilationFailureOfAnAttemptWithoutAPlanPinStaysInTheLegacyPipeline() {
        var execution = execution(GradingEvaluator.LLM);
        when(executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc("run")).thenReturn(List.of(execution));
        var correction = EngineCorrectionEntity.builder().status(EngineCorrectionStatus.NO_COMPILE).build();
        correction.exposeCompilationFailure();
        when(corrections.findByExecutionId(execution.getId())).thenReturn(Optional.of(correction));
        when(plans.includes("attempt")).thenReturn(false);

        assertThat(trigger.afterInternalCorrection("run")).isEqualTo(Action.WAIT_FOR_SANDBOX);

        verifyNoInteractions(compilationFailures, router);
    }

    @Test
    void anUnexposedCompilationFailureWaitsInsteadOfClosingThePlan() {
        var execution = execution(GradingEvaluator.LLM);
        when(executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc("run")).thenReturn(List.of(execution));
        var correction = EngineCorrectionEntity.builder().status(EngineCorrectionStatus.NO_COMPILE).build();
        correction.markEvidenceOnly();
        when(corrections.findByExecutionId(execution.getId())).thenReturn(Optional.of(correction));
        when(plans.includes("attempt")).thenReturn(true);

        assertThat(trigger.afterInternalCorrection("run")).isEqualTo(Action.WAIT_FOR_SANDBOX);

        verifyNoInteractions(compilationFailures);
    }

    @Test
    void aPinnedPlanAttemptAllocatesItsDurableRunInsteadOfTheLegacyRoute() {
        var execution = execution(GradingEvaluator.LLM);
        when(executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc("run")).thenReturn(List.of(execution));
        var correction = EngineCorrectionEntity.builder().status(EngineCorrectionStatus.COMPLETED).build();
        correction.markEvidenceOnly();
        when(corrections.findByExecutionId(execution.getId())).thenReturn(Optional.of(correction));
        when(plans.includes("attempt")).thenReturn(true);

        assertThat(trigger.afterInternalCorrection("run")).isEqualTo(Action.PLAN_RUN);

        verify(plans).start("attempt", execution.getId(), NOW);
        verifyNoInteractions(router);
    }

    @Test
    void anAttemptWithoutAPlanPinKeepsTheLegacyRoute() {
        var execution = execution(GradingEvaluator.LLM);
        when(executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc("run")).thenReturn(List.of(execution));
        var correction = EngineCorrectionEntity.builder().status(EngineCorrectionStatus.COMPLETED).build();
        correction.markEvidenceOnly();
        when(corrections.findByExecutionId(execution.getId())).thenReturn(Optional.of(correction));
        when(plans.includes("attempt")).thenReturn(false);
        when(router.route(eq("attempt"), any())).thenReturn(new RepositoryGradingRouter.Route(Action.PREPARE_INFERENCE, null));

        assertThat(trigger.afterInternalCorrection("run")).isEqualTo(Action.PREPARE_INFERENCE);

        verify(plans, never()).start(any(), any(), any());
        verify(router).route(eq("attempt"), any());
        verifyNoInteractions(compilationFailures);
    }

    @Test
    void duplicateHandoffsReuseOneInferenceIdentityAndBindTheExactCorrection() {
        var execution = execution(GradingEvaluator.LLM);
        when(executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc("run")).thenReturn(List.of(execution));
        var correction = EngineCorrectionEntity.builder().status(EngineCorrectionStatus.COMPLETED).build();
        correction.markEvidenceOnly();
        when(corrections.findByExecutionId(execution.getId())).thenReturn(Optional.of(correction));
        when(router.route(eq("attempt"), any())).thenReturn(new RepositoryGradingRouter.Route(Action.PREPARE_INFERENCE, null));

        trigger.afterInternalCorrection("run");
        trigger.afterInternalCorrection("run");

        var ids = ArgumentCaptor.forClass(UUID.class);
        verify(router, times(2)).route(eq("attempt"), ids.capture());
        assertThat(ids.getAllValues().get(0)).isEqualTo(ids.getAllValues().get(1));
        verify(corrections, never()).findFirstByAttemptIdOrderByCreationDatetimeDesc(any());
    }

    @Test
    void internalAndUnfinishedRunsNeverReachTheLlmRouter() {
        when(executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc("run"))
                .thenReturn(List.of(execution(GradingEvaluator.INTERNAL)));
        assertThat(trigger.afterInternalCorrection("run")).isEqualTo(Action.INTERNAL_EVALUATION);
        when(executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc("run"))
                .thenReturn(List.of(execution(GradingEvaluator.LLM)));
        assertThat(trigger.afterInternalCorrection("run")).isEqualTo(Action.WAIT_FOR_SANDBOX);
        verifyNoInteractions(router);
    }

    @Test
    void aRunWithDuplicateExecutionsRoutesTheFinishedOneInsteadOfFailing() {
        var waiting = execution(GradingEvaluator.LLM, ExecutionStatus.WAITING);
        var done = execution(GradingEvaluator.LLM);
        when(executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc("run"))
                .thenReturn(List.of(waiting, done));
        var correction = EngineCorrectionEntity.builder().status(EngineCorrectionStatus.COMPLETED).build();
        correction.markEvidenceOnly();
        when(corrections.findByExecutionId(done.getId())).thenReturn(Optional.of(correction));
        when(router.route(eq("attempt"), any())).thenReturn(new RepositoryGradingRouter.Route(Action.PREPARE_INFERENCE, null));

        assertThat(trigger.afterInternalCorrection("run")).isEqualTo(Action.PREPARE_INFERENCE);

        verify(corrections).findByExecutionId(done.getId());
        verify(corrections, never()).findByExecutionId(waiting.getId());
    }

    @Test
    void aRunWithNoFinishedExecutionWaitsForTheSandboxAndAnUnknownRunIsIgnored() {
        var first = execution(GradingEvaluator.LLM, ExecutionStatus.WAITING);
        var second = execution(GradingEvaluator.LLM, ExecutionStatus.WAITING);
        when(executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc("run")).thenReturn(List.of(first, second));
        assertThat(trigger.afterInternalCorrection("run")).isEqualTo(Action.WAIT_FOR_SANDBOX);
        assertThat(trigger.afterInternalCorrection("unknown")).isEqualTo(Action.INTERNAL_EVALUATION);
        verifyNoInteractions(router);
    }

    @Test
    void aRunRoutesTheNewestFinishedExecutionAndNeverTheOlderClosedDuplicate() {
        var closedDuplicate = execution(GradingEvaluator.LLM, ExecutionStatus.DONE, "attempt", at(0));
        var effective = execution(GradingEvaluator.LLM, ExecutionStatus.DONE, "attempt", at(1));
        when(executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc("run"))
                .thenReturn(List.of(closedDuplicate, effective));
        var correction = EngineCorrectionEntity.builder().status(EngineCorrectionStatus.COMPLETED).build();
        correction.markEvidenceOnly();
        when(corrections.findByExecutionId(effective.getId())).thenReturn(Optional.of(correction));
        when(router.route(eq("attempt"), any())).thenReturn(new RepositoryGradingRouter.Route(Action.PREPARE_INFERENCE, null));

        assertThat(trigger.afterInternalCorrection("run")).isEqualTo(Action.PREPARE_INFERENCE);

        verify(corrections).findByExecutionId(effective.getId());
        verify(corrections, never()).findByExecutionId(closedDuplicate.getId());
    }

    @Test
    void theExecutionIsChosenAmongThoseOfTheAttemptThatOwnsTheRun() {
        var own = execution(GradingEvaluator.LLM, ExecutionStatus.DONE, "attempt", at(0));
        var foreign = execution(GradingEvaluator.LLM, ExecutionStatus.DONE, "other", at(5));
        when(executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc("run"))
                .thenReturn(List.of(own, foreign));
        var correction = EngineCorrectionEntity.builder().status(EngineCorrectionStatus.COMPLETED).build();
        correction.markEvidenceOnly();
        when(corrections.findByExecutionId(own.getId())).thenReturn(Optional.of(correction));
        when(router.route(eq("attempt"), any())).thenReturn(new RepositoryGradingRouter.Route(Action.PREPARE_INFERENCE, null));

        trigger.afterInternalCorrection("run");

        verify(router).route(eq("attempt"), any());
        verify(corrections, never()).findByExecutionId(foreign.getId());
    }

    @Test
    void theExecutionIdBreaksTheTieOfExecutionsCreatedAtTheSameInstant() {
        var first = execution(GradingEvaluator.LLM, ExecutionStatus.DONE, "attempt", at(0));
        var second = execution(GradingEvaluator.LLM, ExecutionStatus.DONE, "attempt", at(0));
        var expected = first.getId().compareTo(second.getId()) > 0 ? first : second;
        var other = expected == first ? second : first;
        when(executions.findAllBySandboxExecutionIdOrderByCreationDatetimeAsc("run"))
                .thenReturn(List.of(first, second));
        var correction = EngineCorrectionEntity.builder().status(EngineCorrectionStatus.COMPLETED).build();
        correction.markEvidenceOnly();
        when(corrections.findByExecutionId(expected.getId())).thenReturn(Optional.of(correction));
        when(router.route(eq("attempt"), any())).thenReturn(new RepositoryGradingRouter.Route(Action.PREPARE_INFERENCE, null));

        trigger.afterInternalCorrection("run");

        verify(corrections).findByExecutionId(expected.getId());
        verify(corrections, never()).findByExecutionId(other.getId());
    }

    private static java.time.Instant at(int seconds) {
        return java.time.Instant.parse("2026-10-23T19:02:35Z").plusSeconds(seconds);
    }

    private static ExecutionEntity execution(GradingEvaluator evaluator) {
        return execution(evaluator, ExecutionStatus.DONE);
    }

    private static ExecutionEntity execution(GradingEvaluator evaluator, ExecutionStatus status) {
        return execution(evaluator, status, "attempt", at(0));
    }

    private static ExecutionEntity execution(GradingEvaluator evaluator, ExecutionStatus status, String attemptId,
            java.time.Instant created) {
        return ExecutionEntity.builder().id(UUID.randomUUID()).type(ExecutionType.SUBMIT).status(status)
                .creationDatetime(created)
                .attempt(AttemptEntity.builder().id(attemptId).gradingEvaluator(evaluator).build()).build();
    }
}
