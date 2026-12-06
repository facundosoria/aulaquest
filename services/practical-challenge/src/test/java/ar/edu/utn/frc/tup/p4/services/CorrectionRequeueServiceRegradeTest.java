package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.CorrectionRequeueResponse;
import ar.edu.utn.frc.tup.p4.engine.sweeper.PartialCorrectionStore;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CorrectionHasSandboxRunException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRegradeClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRejectedException;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxUnavailableException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Requeue of a failed correction that has a Sandbox run: the regrade is requested first, with the key the
 * store computed, and the correction is reopened only after the Sandbox accepted it.
 */
@ExtendWith(MockitoExtension.class)
class CorrectionRequeueServiceRegradeTest {

    private static final String ATTEMPT_ID = "attempt-1";

    private static final String TEACHER = "teacher-1";

    private static final String RUN_ID = "run-42";

    private static final String KEY = "regrade-key-1";

    @Mock
    private AttemptJpaRepository attemptRepository;

    @Mock
    private EngineCorrectionJpaRepository correctionRepository;

    @Mock
    private AttemptReadAccessPolicy accessPolicy;

    @Mock
    private PartialCorrectionStore store;

    @Mock
    private SandboxRegradeClient regradeClient;

    private CorrectionRequeueService service;

    private final UUID correctionId = UUID.randomUUID();

    @BeforeEach
    void wiresTheService() {
        service = new CorrectionRequeueService(attemptRepository, correctionRepository, accessPolicy, store,
                regradeClient);
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(mock(AttemptEntity.class)));
        when(correctionRepository.findByIdAndAttemptId(correctionId, ATTEMPT_ID))
                .thenReturn(Optional.of(mock(EngineCorrectionEntity.class)));
        when(store.findRegradeTarget(correctionId))
                .thenReturn(Optional.of(new PartialCorrectionStore.RegradeTarget(RUN_ID, KEY)));
    }

    @Test
    void regradesTheRunWithTheStableKeyAndThenReopensTheCorrection() {
        when(store.reopenAfterRegrade(any(), any())).thenReturn(true);

        CorrectionRequeueResponse answer = service.requeue(ATTEMPT_ID, correctionId, TEACHER);

        assertThat(answer.getStatus()).isEqualTo("PARTIAL");
        assertThat(answer.isRequeued()).isTrue();
        var order = inOrder(regradeClient, store);
        order.verify(regradeClient).regrade(RUN_ID, KEY);
        order.verify(store).reopenAfterRegrade(any(UUID.class), any(Instant.class));
        verify(store, never()).requeue(any(), any());
    }

    @Test
    void aRefusedRegradeAnswersTheRunFailedConflictAndLeavesTheCorrectionAlone() {
        doThrow(new SandboxRejectedException("no")).when(regradeClient).regrade(RUN_ID, KEY);

        assertThatThrownBy(() -> service.requeue(ATTEMPT_ID, correctionId, TEACHER))
                .isInstanceOf(CorrectionHasSandboxRunException.class);

        verify(store, never()).reopenAfterRegrade(any(), any());
    }

    @Test
    void anUnreachableSandboxPropagatesAndLeavesTheCorrectionAlone() {
        doThrow(new SandboxUnavailableException("down")).when(regradeClient).regrade(RUN_ID, KEY);

        assertThatThrownBy(() -> service.requeue(ATTEMPT_ID, correctionId, TEACHER))
                .isInstanceOf(SandboxUnavailableException.class);

        verify(store, never()).reopenAfterRegrade(any(), any());
    }
}
