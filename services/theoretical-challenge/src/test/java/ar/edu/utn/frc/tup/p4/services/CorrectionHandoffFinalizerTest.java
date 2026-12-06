package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU96-CA2 - El finalizador asienta las sugerencias de una entrega solo si todas sus respuestas pendientes son
 * promovibles, y solo mientras el motor todavia toma la nota.
 */
@ExtendWith(MockitoExtension.class)
class CorrectionHandoffFinalizerTest {

    private static final Instant FINALIZE = Instant.parse("2026-10-23T10:50:00Z");

    private static final BigDecimal ASSIGNED = new BigDecimal("50.00");

    @Mock
    private EvaluationItemRepository details;

    @Mock
    private ManualCorrectionRepository corrections;

    @Mock
    private ManualCorrectionService manualCorrections;

    private CorrectionHandoffFinalizer finalizer;

    private EvaluationEntity evaluation;

    @BeforeEach
    void setUp() {
        finalizer = new CorrectionHandoffFinalizer(details, corrections,
                HandoffTestSettings.policy(HandoffTestSettings.defaults()), manualCorrections);
        evaluation = EvaluationEntity.builder().id(UUID.randomUUID()).status(EvaluationStatus.PENDING)
                .finalizeAt(FINALIZE).correctionDueAt(FINALIZE.plus(Duration.ofMinutes(10)))
                .engineDueAt(FINALIZE.plus(Duration.ofMinutes(70))).build();
        lenient().when(corrections.findActivePendingItemIds(any())).thenReturn(List.of(1L, 2L));
    }

    @Test
    @DisplayName("HU96 R02 - si una pendiente se dio de baja (ella, su pregunta del contenido o el contenido), no asienta")
    void skipsDeletedAnswers() {
        when(details.findByEvaluationId(evaluation.getId())).thenReturn(List.of(item(1L, 10L), item(3L, 12L)));

        assertThat(finalizer.tryFinalize(evaluation, FINALIZE)).isFalse();

        verify(manualCorrections, never()).acceptSuggestionAsSystem(any(), any(), any());
    }

    @Test
    @DisplayName("HU96 CA2 escenario 2 - con todas las respuestas promovibles asienta cada sugerencia")
    void promotesWhenEveryPendingAnswerIsPromotable() {
        final EvaluationItemEntity first = item(1L, 10L);
        final EvaluationItemEntity second = item(2L, 11L);
        final ManualCorrectionEntity firstEntry = suggested(1L, "JUDGED_CONFIDENT");
        final ManualCorrectionEntity secondEntry = suggested(2L, "JUDGED_CONFIDENT");
        when(details.findByEvaluationId(evaluation.getId())).thenReturn(List.of(first, second));
        when(corrections.findByEvaluationItemIdInAndDeletedAtIsNull(anyList())).thenReturn(List.of(firstEntry, secondEntry));

        assertThat(finalizer.tryFinalize(evaluation, FINALIZE)).isTrue();

        verify(manualCorrections).acceptSuggestionAsSystem(evaluation, firstEntry, 10L);
        verify(manualCorrections).acceptSuggestionAsSystem(evaluation, secondEntry, 11L);
    }

    @Test
    @DisplayName("HU96 CA2 - con una sola respuesta no promovible no asienta ninguna (todo o nada)")
    void promotesNothingWhenOneIsNotPromotable() {
        when(details.findByEvaluationId(evaluation.getId())).thenReturn(List.of(item(1L, 10L), item(2L, 11L)));
        when(corrections.findByEvaluationItemIdInAndDeletedAtIsNull(anyList()))
                .thenReturn(List.of(suggested(1L, "JUDGED_CONFIDENT"), suggested(2L, "FULL_COVERAGE")));

        assertThat(finalizer.tryFinalize(evaluation, FINALIZE)).isFalse();

        verify(manualCorrections, never()).acceptSuggestionAsSystem(any(), any(), any());
    }

    @Test
    @DisplayName("HU96 review PR #108 - un JUDGED_CONFIDENT del camino sin IA o que pide revision no se asienta")
    void judgedConfidentWithoutTheJudgeIsNotPromoted() {
        final ManualCorrectionEntity noAi = new ManualCorrectionEntity(UUID.randomUUID(), 1L, FINALIZE);
        noAi.requestSuggestion(FINALIZE);
        noAi.recordSuggestion(true, "JUDGED_CONFIDENT", false, HandoffTestSettings.NO_AI_DETAIL, FINALIZE);
        when(details.findByEvaluationId(evaluation.getId())).thenReturn(List.of(item(1L, 10L)));
        when(corrections.findByEvaluationItemIdInAndDeletedAtIsNull(anyList())).thenReturn(List.of(noAi));

        assertThat(finalizer.tryFinalize(evaluation, FINALIZE)).isFalse();

        verify(manualCorrections, never()).acceptSuggestionAsSystem(any(), any(), any());
    }

    @Test
    @DisplayName("HU96 CA3 - las respuestas que ya corrigio el profesor no se tocan; solo cuentan las pendientes")
    void ignoresAnswersTheTeacherAlreadyGraded() {
        final EvaluationItemEntity graded = new EvaluationItemEntity(evaluation.getId(), 10L, ASSIGNED, new BigDecimal("5.00"));
        ReflectionTestUtils.setField(graded, "id", 1L);
        final EvaluationItemEntity pending = item(2L, 11L);
        final ManualCorrectionEntity entry = suggested(2L, "JUDGED_CONFIDENT");
        when(details.findByEvaluationId(evaluation.getId())).thenReturn(List.of(graded, pending));
        when(corrections.findByEvaluationItemIdInAndDeletedAtIsNull(List.of(2L))).thenReturn(List.of(entry));

        assertThat(finalizer.tryFinalize(evaluation, FINALIZE)).isTrue();

        verify(manualCorrections).acceptSuggestionAsSystem(evaluation, entry, 11L);
        verify(manualCorrections, never()).acceptSuggestionAsSystem(any(), any(), eq(10L));
    }

    @Test
    @DisplayName("HU96 - antes de finalize_at, despues del plazo del motor o con el intento vencido por el motor, no asienta")
    void respectsTheWindow() {
        lenient().when(details.findByEvaluationId(any())).thenReturn(List.of(item(1L, 10L)));

        assertThat(finalizer.tryFinalize(evaluation, FINALIZE.minusSeconds(1))).isFalse();
        assertThat(finalizer.tryFinalize(evaluation, evaluation.getEngineDueAt())).isFalse();
        evaluation.setEngineExpiredAt(FINALIZE);
        assertThat(finalizer.tryFinalize(evaluation, FINALIZE)).isFalse();

        verify(manualCorrections, never()).acceptSuggestionAsSystem(any(), any(), any());
    }

    @Test
    @DisplayName("HU96 R1 - recupera una entrega pasada la HU82 y antes del plazo del motor (servicio caido)")
    void recoversAfterTheHu82DeadlineWhileTheEngineIsOpen() {
        final ManualCorrectionEntity entry = suggested(1L, "JUDGED_CONFIDENT");
        when(details.findByEvaluationId(evaluation.getId())).thenReturn(List.of(item(1L, 10L)));
        when(corrections.findByEvaluationItemIdInAndDeletedAtIsNull(anyList())).thenReturn(List.of(entry));

        assertThat(finalizer.tryFinalize(evaluation, evaluation.getCorrectionDueAt().plus(Duration.ofMinutes(5)))).isTrue();
    }

    @Test
    @DisplayName("HU96 - una entrega anterior a la HU96 (sin finalize_at) no se toca")
    void ignoresLegacyEvaluations() {
        evaluation.setFinalizeAt(null);

        assertThat(finalizer.tryFinalize(evaluation, FINALIZE)).isFalse();
    }

    private EvaluationItemEntity item(final Long id, final Long contentItemId) {
        final EvaluationItemEntity item = new EvaluationItemEntity(evaluation.getId(), contentItemId, ASSIGNED, null);
        ReflectionTestUtils.setField(item, "id", id);
        return item;
    }

    private static ManualCorrectionEntity suggested(final Long evaluationItemId, final String reason) {
        final ManualCorrectionEntity entry = new ManualCorrectionEntity(UUID.randomUUID(), evaluationItemId, FINALIZE);
        entry.requestSuggestion(FINALIZE);
        entry.recordSuggestion(true, reason, false, HandoffTestSettings.JUDGE_DETAIL, FINALIZE);
        return entry;
    }
}
