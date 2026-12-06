package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.EvaluationRequest;
import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchOutcome;
import ar.edu.utn.frc.tup.p4.engine.input.SandboxRequestMapper;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.sweeper.PartialCorrectionStore;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRequestException;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * A frozen attempt whose PARTIAL correction never got a Sandbox run id is completed in place: the
 * solution is handed over again for that same correction, never stored a second time.
 */
class PartialCorrectionRedispatcherTest {

    private static final String ATTEMPT_ID = "attempt-1";

    private final EngineCorrectionJpaRepository corrections = mock(EngineCorrectionJpaRepository.class);
    private final PartialCorrectionStore store = mock(PartialCorrectionStore.class);
    private final EngineService engine = mock(EngineService.class);
    private final EngineCorrectionWriter writer = mock(EngineCorrectionWriter.class);
    private final PartialCorrectionRedispatcher redispatcher = new PartialCorrectionRedispatcher(corrections, store,
            engine, new SandboxRequestMapper(new ToolchainRegistry(List.of(new JavaToolchainModule()))), writer);

    private final UUID correctionId = UUID.randomUUID();
    private final EvaluationProfile profile = mock(EvaluationProfile.class);

    private static EvaluationRequest request() {
        return EvaluationRequest.builder().submissionId(ATTEMPT_ID).language(ProgrammingLanguage.JAVA)
                .files(List.of(EvaluationRequest.SourceFileRequest.builder().path("src/Main.java")
                        .content("class Main {}").build()))
                .build();
    }

    private void aPartialWithoutRunExists() {
        when(corrections.findUnacknowledgedPartialIds(eq(ATTEMPT_ID), any(Pageable.class)))
                .thenReturn(List.of(correctionId));
        when(store.findProfile(correctionId)).thenReturn(Optional.of(profile));
    }

    @Test
    void withoutAPartialCorrectionLackingARunItDoesNothing() {
        when(corrections.findUnacknowledgedPartialIds(eq(ATTEMPT_ID), any(Pageable.class))).thenReturn(List.of());

        assertThat(redispatcher.redispatch(request())).isFalse();

        verifyNoInteractions(engine, writer, store);
    }

    @Test
    void itHandsTheSolutionOverForTheStoredCorrectionAndRecordsTheRunId() {
        aPartialWithoutRunExists();
        when(engine.dispatchOnly(eq(ATTEMPT_ID), any(), eq(profile))).thenReturn(DispatchOutcome.pending("run-9"));

        assertThat(redispatcher.redispatch(request())).isTrue();

        verify(writer).recordSandboxExecutionId(correctionId, "run-9");
    }

    @Test
    void theAttemptIdIsTheCorrelationKeySoTheSandboxCanDeduplicateTheRetry() {
        aPartialWithoutRunExists();
        when(engine.dispatchOnly(any(), any(), any())).thenReturn(DispatchOutcome.pending("run-9"));

        redispatcher.redispatch(request());

        ArgumentCaptor<List<SourceFile>> files = ArgumentCaptor.captor();
        verify(engine).dispatchOnly(eq(ATTEMPT_ID), files.capture(), eq(profile));
        assertThat(files.getValue()).extracting(SourceFile::getPath).containsExactly("src/Main.java");
    }

    @Test
    void anUnreachableSandboxStillHandlesTheCorrectionButRecordsNoRunId() {
        aPartialWithoutRunExists();
        when(engine.dispatchOnly(any(), any(), any())).thenReturn(DispatchOutcome.pending());

        assertThat(redispatcher.redispatch(request())).isTrue();

        verify(writer, never()).recordSandboxExecutionId(any(), any());
    }

    @Test
    void anInvalidSolutionPropagatesSoTheCallerCanStopRetrying() {
        aPartialWithoutRunExists();
        EvaluationRequest empty = EvaluationRequest.builder().submissionId(ATTEMPT_ID)
                .language(ProgrammingLanguage.JAVA).files(List.of()).build();

        assertThatThrownBy(() -> redispatcher.redispatch(empty)).isInstanceOf(InvalidEvaluationRequestException.class);

        verifyNoInteractions(engine, writer);
    }

    @Test
    void aCorrectionWhoseRubricCannotBeReadFailsSoItIsRetriedInsteadOfDuplicated() {
        when(corrections.findUnacknowledgedPartialIds(eq(ATTEMPT_ID), any(Pageable.class)))
                .thenReturn(List.of(correctionId));
        when(store.findProfile(correctionId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> redispatcher.redispatch(request())).isInstanceOf(IllegalStateException.class);

        verifyNoInteractions(engine);
    }
}
