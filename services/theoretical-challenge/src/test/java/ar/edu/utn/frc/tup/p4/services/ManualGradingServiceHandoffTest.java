package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * HU96 - El corte del profesor es {@code finalize_at} y el sistema asienta con su propia guardia: la del motor.
 */
@ExtendWith(MockitoExtension.class)
class ManualGradingServiceHandoffTest {

    private static final Instant FINALIZE = Instant.parse("2026-10-23T10:50:00Z");

    private static final Long CONTENT_ITEM = 20L;

    private static final BigDecimal ASSIGNED = new BigDecimal("50.00");

    @Mock
    private EvaluationRepository evaluations;

    @Mock
    private EvaluationItemRepository details;

    @Mock
    private CorrectionEventWriter events;

    @Test
    @DisplayName("HU96 CA2 R3 - el profesor puede corregir un segundo antes de finalize_at")
    void teacherScoresJustBeforeTheCutoff() {
        final EvaluationEntity evaluation = handoffEvaluation();
        final EvaluationItemEntity item = pendingItem(evaluation);
        stub(evaluation, item);

        service(FINALIZE.minusSeconds(1)).recordScore(evaluation.getId(), CONTENT_ITEM, new BigDecimal("40.00"));

        assertThat(evaluation.getStatus()).isEqualTo(EvaluationStatus.FINAL);
        verify(events).write(evaluation);
    }

    @Test
    @DisplayName("HU96 CA2 R3 - desde finalize_at el profesor ya no puede corregir, aunque la HU82 todavia no vencio")
    void teacherIsRejectedAtTheCutoff() {
        final EvaluationEntity evaluation = handoffEvaluation();
        final EvaluationItemEntity item = pendingItem(evaluation);
        stub(evaluation, item);

        assertThatThrownBy(() -> service(FINALIZE).recordScore(evaluation.getId(), CONTENT_ITEM, new BigDecimal("40.00")))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason()).isEqualTo(ManualGradingService.CORRECTION_EXPIRED);
                });
        assertThat(item.getPointsObtained()).isNull();
    }

    @Test
    @DisplayName("HU96 R3 - una entrega anterior a la HU96 sigue cortando en el vencimiento de la HU82")
    void legacyEvaluationKeepsTheHu82Cutoff() {
        final EvaluationEntity legacy = EvaluationEntity.builder().id(UUID.randomUUID()).status(EvaluationStatus.PENDING)
                .correctionDueAt(FINALIZE.plus(Duration.ofMinutes(10))).build();
        final EvaluationItemEntity item = pendingItem(legacy);
        stub(legacy, item);

        service(FINALIZE).recordScore(legacy.getId(), CONTENT_ITEM, new BigDecimal("40.00"));

        assertThat(legacy.getStatus()).isEqualTo(EvaluationStatus.FINAL);
    }

    @Test
    @DisplayName("HU96 CA2 - el sistema asienta pasado el corte del profesor, mientras el motor no cerro")
    void systemScoresAfterTheTeacherCutoff() {
        final EvaluationEntity evaluation = handoffEvaluation();
        final EvaluationItemEntity item = pendingItem(evaluation);
        when(details.findByEvaluationId(evaluation.getId())).thenReturn(List.of(item));

        service(FINALIZE.plus(Duration.ofMinutes(30))).recordSystemScore(evaluation, CONTENT_ITEM, ASSIGNED);

        assertThat(item.getPointsObtained()).isEqualByComparingTo(ASSIGNED);
        assertThat(evaluation.getStatus()).isEqualTo(EvaluationStatus.FINAL);
        verify(events).write(evaluation);
    }

    @Test
    @DisplayName("HU96 - el sistema no asienta despues del plazo del motor ni si el motor ya lo vencio")
    void systemDoesNotScoreOnceTheEngineClosed() {
        final EvaluationEntity late = handoffEvaluation();
        final EvaluationEntity expiredByEngine = handoffEvaluation();
        expiredByEngine.setEngineExpiredAt(FINALIZE);

        assertThatThrownBy(() -> service(late.getEngineDueAt()).recordSystemScore(late, CONTENT_ITEM, ASSIGNED))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service(FINALIZE).recordSystemScore(expiredByEngine, CONTENT_ITEM, ASSIGNED))
                .isInstanceOf(IllegalStateException.class);
        verify(events, never()).write(late);
    }

    @Test
    @DisplayName("HU96 - la IA no pisa una nota que ya puso el profesor")
    void systemNeverOverwritesTheTeacher() {
        final EvaluationEntity evaluation = handoffEvaluation();
        final EvaluationItemEntity graded = new EvaluationItemEntity(evaluation.getId(), CONTENT_ITEM, ASSIGNED,
                new BigDecimal("10.00"));
        when(details.findByEvaluationId(evaluation.getId())).thenReturn(List.of(graded));

        assertThatThrownBy(() -> service(FINALIZE).recordSystemScore(evaluation, CONTENT_ITEM, ASSIGNED))
                .isInstanceOf(IllegalStateException.class);
        assertThat(graded.getPointsObtained()).isEqualByComparingTo("10.00");
    }

    private ManualGradingService service(final Instant now) {
        // Los cambios de nota de HU54 no pasan por estos caminos de IA: la revision se mockea.
        return new ManualGradingService(evaluations, details, events, Clock.fixed(now, ZoneOffset.UTC),
                new GradeConsolidator(), mock(GradeRevisionService.class), mock(RecalculationProcessor.class),
                mock(IntegrityAnnulmentLiftService.class));
    }

    private void stub(final EvaluationEntity evaluation, final EvaluationItemEntity item) {
        when(evaluations.lockById(evaluation.getId())).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluation.getId())).thenReturn(List.of(item));
    }

    private static EvaluationEntity handoffEvaluation() {
        return EvaluationEntity.builder().id(UUID.randomUUID()).status(EvaluationStatus.PENDING)
                .correctionDueAt(FINALIZE.plus(Duration.ofMinutes(10))).finalizeAt(FINALIZE)
                .engineDueAt(FINALIZE.plus(Duration.ofMinutes(70))).build();
    }

    private static EvaluationItemEntity pendingItem(final EvaluationEntity evaluation) {
        return new EvaluationItemEntity(evaluation.getId(), CONTENT_ITEM, ASSIGNED, null);
    }
}
