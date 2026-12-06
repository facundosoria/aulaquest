package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.Logger;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.domain.Sort;

/**
 * Pruebas unitarias de aislamiento de fallos y barrido de reconciliacion para {@link AttemptRecoverySweep}.
 * Verifica el comportamiento transaccional y defensivo ante errores individuales en lotes de reconciliacion teorica.
 */
@ExtendWith(MockitoExtension.class)
class TheoreticalReconciliationIsolationTest {

    private static final int BATCH_SIZE = 10;

    @Mock
    private AttemptRepository attemptRepository;

    @Mock
    private AttemptFactTransitions factTransitions;

    @Mock
    private AttemptRecoveryStrategy recoveryStrategy;

    @Mock
    private Logger logger;

    private AttemptRecoverySweep recoverySweep;

    @BeforeEach
    void setUp() {
        when(recoveryStrategy.challengeType()).thenReturn(ChallengeType.THEORETICAL);
        recoverySweep = new AttemptRecoverySweep(
                attemptRepository,
                factTransitions,
                recoveryStrategy,
                BATCH_SIZE,
                logger
        );
    }

    @Test
    @DisplayName("Debe aislar la falla de un intento y continuar procesando los demas candidatos del lote")
    void shouldIsolateCandidateFailureAndProcessRemainingCandidatesInBatch() {
        UUID failingId = UUID.randomUUID();
        UUID successfulId = UUID.randomUUID();

        AttemptEntity failingAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(failingId)
                .status(AttemptStatus.STARTED)
                .build();

        AttemptEntity successfulAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(successfulId)
                .status(AttemptStatus.STARTED)
                .build();

        Slice<AttemptEntity> slice = new SliceImpl<>(List.of(failingAttempt, successfulAttempt));
        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.THEORETICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                any(PageRequest.class)
        )).thenReturn(slice);

        RuntimeException simulatedFailure = new IllegalStateException("Remote connection failure");
        when(recoveryStrategy.findSubmission(failingId)).thenThrow(simulatedFailure);

        Instant submittedAt = Instant.parse("2026-10-06T12:00:00Z");
        when(recoveryStrategy.findSubmission(successfulId)).thenReturn(Optional.of(submittedAt));
        when(recoveryStrategy.receiptPrefix()).thenReturn("theoretical:recovery:");
        when(recoveryStrategy.findCorrection(successfulId)).thenReturn(Optional.empty());

        recoverySweep.reconcile();

        verify(logger).warn(
                eq("{}_RECONCILIATION_FAILED attemptId={}"),
                eq(ChallengeType.THEORETICAL),
                eq(failingId),
                eq(simulatedFailure)
        );
        verify(factTransitions).applyFinalization(
                any(UUID.class),
                eq(successfulId),
                eq(submittedAt),
                eq(ChallengeType.THEORETICAL)
        );
        verify(logger).info(
                eq("{}_FINALIZATION_RECOVERED attemptId={}"),
                eq(ChallengeType.THEORETICAL),
                eq(successfulId)
        );
    }

    @Test
    @DisplayName("Debe rotar la pagina correctamente cuando el slice tiene elementos siguientes y reiniciar cuando llega al final")
    void shouldRotatePageOffsetAcrossMultipleSweeps() {
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();

        AttemptEntity attempt1 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id1).status(AttemptStatus.SUBMITTED).build();
        AttemptEntity attempt2 = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(id2).status(AttemptStatus.SUBMITTED).build();

        PageRequest expectedFirstPage = PageRequest.of(0, BATCH_SIZE, Sort.by("id"));
        Slice<AttemptEntity> firstSlice = new SliceImpl<>(List.of(attempt1), expectedFirstPage, true);

        PageRequest expectedSecondPage = PageRequest.of(1, BATCH_SIZE, Sort.by("id"));
        Slice<AttemptEntity> secondSlice = new SliceImpl<>(List.of(attempt2), expectedSecondPage, false);

        PageRequest expectedResetPage = PageRequest.of(0, BATCH_SIZE, Sort.by("id"));
        Slice<AttemptEntity> resetSlice = new SliceImpl<>(Collections.emptyList(), expectedResetPage, false);

        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.THEORETICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                eq(expectedFirstPage)
        )).thenReturn(firstSlice, resetSlice);

        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.THEORETICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                eq(expectedSecondPage)
        )).thenReturn(secondSlice);


        when(recoveryStrategy.findCorrection(any(UUID.class))).thenReturn(Optional.empty());

        // Primera ejecucion: procesa firstSlice y avanza a pagina 1
        recoverySweep.reconcile();

        // Segunda ejecucion: procesa secondSlice y al no tener hasNext vuelve a pagina 0
        recoverySweep.reconcile();

        // Tercera ejecucion: procesa resetSlice comenzando nuevamente en pagina 0
        recoverySweep.reconcile();

        verify(attemptRepository, org.mockito.Mockito.times(2)).findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                ChallengeType.THEORETICAL,
                List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED),
                expectedFirstPage
        );
        verify(attemptRepository, org.mockito.Mockito.times(1)).findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                ChallengeType.THEORETICAL,
                List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED),
                expectedSecondPage
        );
    }

    @Test
    @DisplayName("Debe reconciliar una correccion existente cuando el intento se encuentra en estado SUBMITTED")
    void shouldRecoverCorrectionForSubmittedAttempt() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity submittedAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.SUBMITTED)
                .build();

        Slice<AttemptEntity> slice = new SliceImpl<>(List.of(submittedAttempt));
        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.THEORETICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                any(PageRequest.class)
        )).thenReturn(slice);

        CorrectionFact correction = new CorrectionFact("COMPLETED", BigDecimal.valueOf(95.50));
        when(recoveryStrategy.findCorrection(attemptId)).thenReturn(Optional.of(correction));
        when(recoveryStrategy.receiptPrefix()).thenReturn("theoretical:recovery:");
        when(recoveryStrategy.correctionScoreKey(correction)).thenReturn("95.50");

        recoverySweep.reconcile();

        verify(recoveryStrategy, never()).findSubmission(any());
        verify(factTransitions).correctAttempt(
                any(UUID.class),
                eq(attemptId),
                eq(correction),
                eq(ChallengeType.THEORETICAL)
        );
        verify(logger).info(
                eq("{}_CORRECTION_RECOVERED attemptId={}"),
                eq(ChallengeType.THEORETICAL),
                eq(attemptId)
        );
    }

    @Test
    @DisplayName("No debe aplicar transiciones si un intento STARTED no posee envio registrado en el proveedor remoto")
    void shouldNotApplyTransitionsWhenStartedAttemptHasNoRemoteSubmission() {
        UUID attemptId = UUID.randomUUID();
        AttemptEntity startedAttempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .status(AttemptStatus.STARTED)
                .build();

        Slice<AttemptEntity> slice = new SliceImpl<>(List.of(startedAttempt));
        when(attemptRepository.findByChallengeTypeAndDeletedAtIsNullAndStatusIn(
                eq(ChallengeType.THEORETICAL),
                eq(List.of(AttemptStatus.STARTED, AttemptStatus.SUBMITTED)),
                any(PageRequest.class)
        )).thenReturn(slice);

        when(recoveryStrategy.findSubmission(attemptId)).thenReturn(Optional.empty());

        recoverySweep.reconcile();

        verify(factTransitions, never()).applyFinalization(any(), any(), any(), any());
        verify(recoveryStrategy, never()).findCorrection(any());
    }

    @Test
    @DisplayName("Debe rechazar un tamano de lote menor a 1 con IllegalArgumentException descriptiva")
    void shouldRejectInvalidBatchSizeUponConstruction() {
        assertThatThrownBy(() -> new AttemptRecoverySweep(
                attemptRepository,
                factTransitions,
                recoveryStrategy,
                0,
                logger
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Theoretical reconciliation batch size must be positive");
    }
}
