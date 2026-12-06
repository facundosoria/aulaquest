package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptCompletionService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptResolutionDuration;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalAttemptEventReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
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

/**
 * Pruebas unitarias de casos de borde y condiciones extremas en transiciones de hechos para {@link AttemptFactTransitions}.
 * Maximiza la cobertura de ramas en idempotencia, validacion de notas, reuso de IDs con datos inconsistentes
 * y colisiones de estado en intentos teoricos y practicos.
 */
@ExtendWith(MockitoExtension.class)
class TheoreticalAttemptFactTransitionsEdgeCasesTest {

    private static final UUID ATTEMPT_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID CHALLENGE_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID VERSION_ID = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
    private static final UUID EVENT_ID = UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd");
    private static final Instant SUBMITTED_INSTANT = Instant.parse("2026-10-06T12:00:00Z");

    @Mock
    private AttemptRepository attempts;

    @Mock
    private ChallengeVersionRepository versions;

    @Mock
    private ChallengeRepository challenges;

    @Mock
    private PracticalAttemptEventReceiptRepository receipts;

    @Mock
    private AttemptResolutionDuration resolutionDuration;

    @Mock
    private AttemptCompletionService completion;

    @Mock
    private AttemptClosureOutbox outbox;

    @Mock
    private AttemptCriterionScoreRepository criterionScores;

    private AttemptFactTransitions transitions;
    private AttemptEntity attemptEntity;

    @BeforeEach
    void setUp() {
        transitions = new AttemptFactTransitions(
                attempts,
                versions,
                challenges,
                receipts,
                resolutionDuration,
                completion,
                outbox,
                criterionScores
        );

        attemptEntity = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .status(AttemptStatus.STARTED)
                .startedAt(LocalDateTime.parse("2026-10-06T10:00:00"))
                .expiresAt(LocalDateTime.parse("2026-10-06T13:00:00"))
                .correctionIdempotencyKey("idem-edge-key-01")
                .build();
    }

    @Test
    @DisplayName("Debe rechazar la finalizacion si el tipo de desafio no coincide con el registrado en el repositorio")
    void shouldRejectFinalizationWhenChallengeTypeMismatch() {
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(false);

        assertThatThrownBy(() -> transitions.applyFinalization(
                EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Attempt does not belong to the event producer's challenge type");
    }

    @Test
    @DisplayName("Debe detectar reuso de eventId con diferente attemptId y lanzar IllegalStateException")
    void shouldDetectEventIdReusedWithDifferentAttemptId() {
        UUID differentAttemptId = UUID.randomUUID();
        PracticalAttemptEventReceiptEntity existingReceipt = new PracticalAttemptEventReceiptEntity(
                EVENT_ID,
                differentAttemptId,
                AttemptFactTransitions.FINALIZED,
                true,
                null,
                null
        );

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.of(existingReceipt));

        assertThatThrownBy(() -> transitions.applyFinalization(
                EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Practical event ID reused with different content");
    }

    @Test
    @DisplayName("Debe detectar reuso de eventId con diferente eventType y lanzar IllegalStateException")
    void shouldDetectEventIdReusedWithDifferentEventType() {
        PracticalAttemptEventReceiptEntity existingReceipt = new PracticalAttemptEventReceiptEntity(
                EVENT_ID,
                ATTEMPT_ID,
                AttemptFactTransitions.CORRECTED,
                true,
                "COMPLETED",
                new BigDecimal("80.00")
        );

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.of(existingReceipt));

        assertThatThrownBy(() -> transitions.applyFinalization(
                EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Practical event ID reused with different content");
    }

    @Test
    @DisplayName("Debe detectar reuso de eventId con diferente status de correccion y lanzar IllegalStateException")
    void shouldDetectEventIdReusedWithDifferentCorrectionStatus() {
        CorrectionFact fact = new CorrectionFact("COMPLETED", new BigDecimal("75.00"));
        PracticalAttemptEventReceiptEntity existingReceipt = new PracticalAttemptEventReceiptEntity(
                EVENT_ID,
                ATTEMPT_ID,
                AttemptFactTransitions.CORRECTED,
                true,
                "OTHER_STATUS",
                new BigDecimal("75.00")
        );

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.of(existingReceipt));

        assertThatThrownBy(() -> transitions.correctAttempt(
                EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Practical event ID reused with different content");
    }

    @Test
    @DisplayName("Debe detectar reuso de eventId con diferente score y lanzar IllegalStateException")
    void shouldDetectEventIdReusedWithDifferentQualityScore() {
        CorrectionFact fact = new CorrectionFact("COMPLETED", new BigDecimal("75.00"));
        PracticalAttemptEventReceiptEntity existingReceipt = new PracticalAttemptEventReceiptEntity(
                EVENT_ID,
                ATTEMPT_ID,
                AttemptFactTransitions.CORRECTED,
                true,
                "COMPLETED",
                new BigDecimal("90.00")
        );

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.of(existingReceipt));

        assertThatThrownBy(() -> transitions.correctAttempt(
                EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Practical event ID reused with different content");
    }

    @Test
    @DisplayName("Debe registrar advertencia si la entrega es tardia y el temporizador en outbox ya habia sido reclamado")
    void shouldLogWarningWhenLateSubmissionAndOutboxAlarmAlreadyClaimed() {
        // Configuramos expiresAt muy en el pasado respecto a SUBMITTED_INSTANT para provocar entrega tardia (isLate = true)
        attemptEntity.setExpiresAt(LocalDateTime.ofInstant(SUBMITTED_INSTANT.minusSeconds(3600), ZoneId.systemDefault()));

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
        when(versions.findById(VERSION_ID)).thenReturn(Optional.empty());
        when(resolutionDuration.calculate(any(), any())).thenReturn(7200L);
        when(outbox.cancelScheduledExpiration(ATTEMPT_ID)).thenReturn(0);
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(Collections.emptyList());

        transitions.applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL);

        assertThat(attemptEntity.getIsLate()).isTrue();
        assertThat(attemptEntity.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        verify(attempts).saveAndFlush(attemptEntity);
    }

    /**
     * Verifies that when a theoretical attempt is finalized on time before its expiresAt deadline,
     * the deferred expiration outbox alarm is cancelled via
     * {@link ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox#cancelScheduledExpiration(UUID)}
     * and the attempt transitions to SUBMITTED with isLate set to false.
     */
    @Test
    @DisplayName("Entrega a tiempo de intento teorico cancela la alarma diferida de expiracion y marca isLate = false")
    void shouldCancelScheduledExpirationWhenTheoreticalAttemptDeliveredOnTime() {
        // Arrange: set expiresAt one hour after submitted instant and mock dependencies
        attemptEntity.setExpiresAt(
                LocalDateTime.ofInstant(SUBMITTED_INSTANT.plusSeconds(3600), ZoneId.systemDefault()));

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
        when(versions.findById(VERSION_ID)).thenReturn(Optional.empty());
        when(resolutionDuration.calculate(any(), any())).thenReturn(1800L);
        when(outbox.cancelScheduledExpiration(ATTEMPT_ID)).thenReturn(1);
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(Collections.emptyList());

        // Act: apply theoretical finalization fact
        transitions.applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL);

        // Assert: attempt is SUBMITTED and not late; scheduled expiration alarm cancelled
        assertThat(attemptEntity.getIsLate()).isFalse();
        assertThat(attemptEntity.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        verify(outbox).cancelScheduledExpiration(ATTEMPT_ID);
        verify(attempts).saveAndFlush(attemptEntity);
    }

    @Test
    @DisplayName("Debe lanzar IllegalStateException si un intento en STARTED ya posee una correccion pendiente y llega otra sin correlation id")
    void shouldRejectSecondUncorrelatedCorrectionWhileAttemptStarted() {
        CorrectionFact firstFact = new CorrectionFact("COMPLETED", new BigDecimal("80.00"));
        PracticalAttemptEventReceiptEntity existingPending = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(),
                ATTEMPT_ID,
                AttemptFactTransitions.CORRECTED,
                false,
                "COMPLETED",
                new BigDecimal("80.00")
        );

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(List.of(existingPending));

        assertThatThrownBy(() -> transitions.correctAttempt(
                EVENT_ID, ATTEMPT_ID, firstFact, ChallengeType.THEORETICAL
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("A correction without a run ID cannot supersede a pending correction");
    }

    @Test
    @DisplayName("Debe lanzar IllegalStateException si applyFinalization encuentra multiples correcciones pendientes no correlacionadas")
    void shouldRejectFinalizationWhenMultiplePendingCorrectionsFound() {
        PracticalAttemptEventReceiptEntity p1 = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED, false, "COMPLETED", new BigDecimal("80.00"));
        PracticalAttemptEventReceiptEntity p2 = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED, false, "COMPLETED", new BigDecimal("85.00"));

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
        when(versions.findById(VERSION_ID)).thenReturn(Optional.empty());
        when(resolutionDuration.calculate(any(), any())).thenReturn(3600L);
        when(outbox.cancelScheduledExpiration(ATTEMPT_ID)).thenReturn(1);
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(List.of(p1, p2));

        assertThatThrownBy(() -> transitions.applyFinalization(
                EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Multiple uncorrelated corrections require reconciliation");
    }

    @Test
    @DisplayName("Debe lanzar IllegalArgumentException si la correccion ungraded no tiene razon o tiene nota no nula")
    void shouldRejectUngradedCorrectionWithInvalidParameters() {
        CorrectionFact withScore = new CorrectionFact("MANUAL_REVIEW", new BigDecimal("50.00"));
        assertThatThrownBy(() -> transitions.correctAttempt(
                EVENT_ID, ATTEMPT_ID, withScore, ChallengeType.THEORETICAL
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("An ungraded practical correction needs a reason and no score");

        CorrectionFact blankReason = new CorrectionFact("   ", null);
        assertThatThrownBy(() -> transitions.correctAttempt(
                EVENT_ID, ATTEMPT_ID, blankReason, ChallengeType.THEORETICAL
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("An ungraded practical correction needs a reason and no score");
    }

    @Test
    @DisplayName("Debe rechazar correccion si el intento no esta en SUBMITTED (ej. ya en PROVISIONING o FAILED previo)")
    void shouldRejectCorrectionWhenAttemptNotSubmitted() {
        attemptEntity.setStatus(AttemptStatus.PROVISIONING);
        CorrectionFact fact = new CorrectionFact("COMPLETED", new BigDecimal("85.00"));

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(Collections.emptyList());

        // Para PROVISIONING, correctAttempt difiere el evento en PracticalAttemptEventReceiptEntity
        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL);

        verify(receipts).save(any(PracticalAttemptEventReceiptEntity.class));
        verify(completion, never()).process(any(), any());
    }

    @Test
    @DisplayName("Debe lanzar IllegalStateException si la finalizacion se invoca sobre un intento que no esta en STARTED ni FAILED")
    void shouldRejectFinalizationWhenAttemptInIllegalState() {
        attemptEntity.setStatus(AttemptStatus.EVALUATING);

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transitions.applyFinalization(
                EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Attempt is not open for submission");
    }

    @Test
    @DisplayName("Debe lanzar IllegalStateException si applyCorrection falla porque completion.process() retorna false")
    void shouldThrowIllegalStateExceptionWhenAttemptAlreadyHasAcademicResult() {
        attemptEntity.setStatus(AttemptStatus.SUBMITTED);
        CorrectionFact fact = new CorrectionFact("COMPLETED", new BigDecimal("85.00"));

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());
        when(completion.process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class))).thenReturn(false);

        assertThatThrownBy(() -> transitions.correctAttempt(
                EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Practical attempt already has an academic result");
    }

    @Test
    @DisplayName("Debe lanzar IllegalStateException en applyCorrection si el intento no esta en SUBMITTED (ej. EVALUATING)")
    void shouldThrowIllegalStateExceptionInApplyCorrectionWhenAttemptIsNotSubmitted() {
        // Al estar en EVALUATING, no entra a STARTED, ni PROVISIONING, ni FAILED, por lo que entra al else y llama a applyCorrection
        attemptEntity.setStatus(AttemptStatus.EVALUATING);
        CorrectionFact fact = new CorrectionFact("COMPLETED", new BigDecimal("85.00"));

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(Collections.emptyList());

        assertThatThrownBy(() -> transitions.correctAttempt(
                EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Attempt is not awaiting its first practical correction");
    }

    @Test
    @DisplayName("Debe rechazar correccion COMPLETED si el quality es nulo")
    void shouldRejectCompletedCorrectionWithNullQuality() {
        CorrectionFact fact = new CorrectionFact("COMPLETED", null);
        assertThatThrownBy(() -> transitions.correctAttempt(
                EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Completed practical correction needs a valid score");
    }

    @Test
    @DisplayName("Debe rechazar correccion no-COMPLETED si el status es nulo")
    void shouldRejectNonCompletedCorrectionWithNullStatus() {
        CorrectionFact fact = new CorrectionFact(null, null);
        assertThatThrownBy(() -> transitions.correctAttempt(
                EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("An ungraded practical correction needs a reason and no score");
    }

    @Test
    @DisplayName("Debe cubrir ramas de coincidencia de recibos existentes cuando status o score difieren")
    void shouldEvaluateReceiptStreamBranchesWhenStatusOrScoreDiffer() {
        attemptEntity.setStatus(AttemptStatus.SUBMITTED);
        CorrectionFact fact = new CorrectionFact("COMPLETED", new BigDecimal("85.00"));

        // Recibo 1: mismo eventType pero diferente status
        PracticalAttemptEventReceiptEntity r1 = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "PENDING", new BigDecimal("85.00"));
        // Recibo 2: mismo eventType y status pero diferente score
        PracticalAttemptEventReceiptEntity r2 = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "COMPLETED", new BigDecimal("90.00"));
        // Recibo 3: mismo eventType y status pero score null
        PracticalAttemptEventReceiptEntity r3 = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "COMPLETED", null);

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(List.of(r1, r2, r3));
        when(completion.process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class))).thenReturn(true);

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL);

        verify(completion).process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class));
        verify(receipts).save(any(PracticalAttemptEventReceiptEntity.class));
    }

    @Test
    @DisplayName("Debe evaluar en el stream de recibos cuando el quality entrante es nulo y el guardado no lo es")
    void shouldEvaluateReceiptStreamWhenIncomingQualityIsNullAndStoredQualityIsNotNull() {
        attemptEntity.setStatus(AttemptStatus.SUBMITTED);
        CorrectionFact fact = new CorrectionFact("PENDING", null);

        // Recibo con mismo status "PENDING" pero con score no nulo
        PracticalAttemptEventReceiptEntity r = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "PENDING", new BigDecimal("75.00"));

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(List.of(r));

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL);

        verify(receipts).save(any(PracticalAttemptEventReceiptEntity.class));
    }

    @Test
    @DisplayName("Debe cubrir ramas de alreadyRecorded cuando el quality del recibo existente es nulo pero el nuevo no lo es")
    void shouldCoverAlreadyRecordedWhenStoredQualityIsNullAndNewQualityIsNotNull() {
        PracticalAttemptEventReceiptEntity storedReceipt = new PracticalAttemptEventReceiptEntity(
                EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "COMPLETED", null);

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.of(storedReceipt));

        CorrectionFact fact = new CorrectionFact("COMPLETED", new BigDecimal("85.00"));

        assertThatThrownBy(() -> transitions.correctAttempt(
                EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Practical event ID reused with different content");
    }

    @Test
    @DisplayName("Debe cubrir ramas de alreadyRecorded cuando el quality entrante es nulo pero el guardado tiene valor")
    void shouldCoverAlreadyRecordedWhenIncomingQualityIsNullAndStoredHasValue() {
        PracticalAttemptEventReceiptEntity storedReceipt = new PracticalAttemptEventReceiptEntity(
                EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "PENDING", new BigDecimal("85.00"));

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.of(storedReceipt));

        CorrectionFact fact = new CorrectionFact("PENDING", null);

        assertThatThrownBy(() -> transitions.correctAttempt(
                EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Practical event ID reused with different content");
    }

    @Test
    @DisplayName("Debe cubrir alreadyRecorded cuando tanto el quality entrante como el almacenado son nulos con mismo status")
    void shouldCoverAlreadyRecordedWhenBothIncomingAndStoredQualityAreNull() {
        PracticalAttemptEventReceiptEntity storedReceipt = new PracticalAttemptEventReceiptEntity(
                EVENT_ID, ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "PENDING", null);

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.of(storedReceipt));

        CorrectionFact fact = new CorrectionFact("PENDING", null);

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL);

        verify(receipts, never()).save(any(PracticalAttemptEventReceiptEntity.class));
        verify(completion, never()).process(any(), any());
    }

    @Test
    @DisplayName("Debe cubrir coincidencia en el stream de recibos cuando el recibo previo tiene un eventType distinto de CORRECTED")
    void shouldEvaluateReceiptStreamBranchWhenStoredEventTypeIsNotCorrected() {
        attemptEntity.setStatus(AttemptStatus.SUBMITTED);
        CorrectionFact fact = new CorrectionFact("COMPLETED", new BigDecimal("85.00"));

        PracticalAttemptEventReceiptEntity nonCorrectedReceipt = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.FINALIZED, true, "COMPLETED", new BigDecimal("85.00"));

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(List.of(nonCorrectedReceipt));
        when(completion.process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class))).thenReturn(true);

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL);

        verify(completion).process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class));
        verify(receipts).save(any(PracticalAttemptEventReceiptEntity.class));
    }

    @Test
    @DisplayName("Debe reutilizar correccion procesada previa cuando ambos status y quality coinciden con diferente escala en BigDecimal")
    void shouldMatchProcessedCorrectionInStreamWithDifferentBigDecimalScales() {
        attemptEntity.setStatus(AttemptStatus.SUBMITTED);
        CorrectionFact fact = new CorrectionFact("COMPLETED", new BigDecimal("85.0"));

        PracticalAttemptEventReceiptEntity existingReceipt = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "COMPLETED", new BigDecimal("85.00"));

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(List.of(existingReceipt));

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL);

        verify(receipts).save(argThat(r -> r.getEventId().equals(EVENT_ID) && r.isProcessed()));
        verify(completion, never()).process(any(), any());
    }

    @Test
    @DisplayName("Debe reutilizar correccion procesada previa cuando ambos status coinciden y ambos son sin nota (null)")
    void shouldMatchProcessedCorrectionInStreamWhenBothScoresAreNull() {
        attemptEntity.setStatus(AttemptStatus.SUBMITTED);
        CorrectionFact fact = new CorrectionFact("MANUAL_PENDING", null);

        PracticalAttemptEventReceiptEntity existingReceipt = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED, true, "MANUAL_PENDING", null);

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(List.of(existingReceipt));

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL);

        verify(receipts).save(argThat(r -> r.getEventId().equals(EVENT_ID) && r.isProcessed()));
        verify(completion, never()).process(any(), any());
    }

    @Test
    @DisplayName("Debe delegar en completion el registro de nota parcial cuando el intento esta FAILED y la correccion incluye nota")
    void shouldRecordPartialResultWhenAttemptIsFailedAndCorrectionHasQuality() {
        attemptEntity.setStatus(AttemptStatus.FAILED);
        attemptEntity.setClosureReason("EXPIRED");
        BigDecimal partialScore = new BigDecimal("75.00");
        CorrectionFact fact = new CorrectionFact("COMPLETED", partialScore);

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(List.of());

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL);

        verify(completion).recordPartialResultForClosedAttempt(eq(ATTEMPT_ID), eq(partialScore));
        verify(receipts).save(argThat(r -> r.getEventId().equals(EVENT_ID) && r.isProcessed()
                && r.getQuality().compareTo(partialScore) == 0));
    }

    @Test
    @DisplayName("No debe registrar nota parcial en completion cuando el intento esta FAILED pero la correccion no trae nota")
    void shouldNotRecordPartialResultWhenAttemptIsFailedAndCorrectionQualityIsNull() {
        attemptEntity.setStatus(AttemptStatus.FAILED);
        attemptEntity.setClosureReason("EXPIRED");
        CorrectionFact fact = new CorrectionFact("MANUAL_PENDING", null);

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, true)).thenReturn(List.of());

        transitions.correctAttempt(EVENT_ID, ATTEMPT_ID, fact, ChallengeType.THEORETICAL);

        verify(completion, never()).recordPartialResultForClosedAttempt(any(), any());
        verify(receipts).save(argThat(r -> r.getEventId().equals(EVENT_ID) && r.isProcessed()
                && r.getQuality() == null));
    }

    @Test
    @DisplayName("Debe procesar recibos pendientes cuando submittedAt de finalizacion coincide exactamente con el guardado")
    void shouldProcessPendingCorrectionsWhenFinalizationSubmittedAtMatchesExisting() {
        LocalDateTime submittedAt = LocalDateTime.ofInstant(SUBMITTED_INSTANT, ZoneId.systemDefault());
        attemptEntity.setStatus(AttemptStatus.SUBMITTED);
        attemptEntity.setSubmittedAt(submittedAt);

        PracticalAttemptEventReceiptEntity pendingReceipt = new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), ATTEMPT_ID, AttemptFactTransitions.CORRECTED, false, "COMPLETED", new BigDecimal("85.00"));

        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attemptEntity));
        when(challenges.existsByIdAndType(CHALLENGE_ID, ChallengeType.THEORETICAL)).thenReturn(true);
        when(receipts.findById(EVENT_ID)).thenReturn(Optional.empty());
        when(receipts.findByAttemptIdAndProcessed(ATTEMPT_ID, false)).thenReturn(List.of(pendingReceipt));
        when(completion.process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class))).thenReturn(true);

        transitions.applyFinalization(EVENT_ID, ATTEMPT_ID, SUBMITTED_INSTANT, ChallengeType.THEORETICAL);

        verify(receipts).save(argThat(receipt ->
                EVENT_ID.equals(receipt.getEventId()) && AttemptFactTransitions.FINALIZED.equals(receipt.getEventType())));
        verify(completion).process(eq(ATTEMPT_ID), any(ResultadoCorreccionRequest.class));
        assertThat(pendingReceipt.isProcessed()).isTrue();
    }
}

