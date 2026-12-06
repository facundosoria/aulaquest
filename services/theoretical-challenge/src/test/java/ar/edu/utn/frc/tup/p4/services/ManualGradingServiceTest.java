package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradeRectificationEntity;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeRectificationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU34-CA2, Task #4795: pruebas unitarias para {@link ManualGradingService}.
 * Valida la regla de longitud minima del motivo y la actualizacion de notas bajo bloqueo pesimista.
 */
@ExtendWith(MockitoExtension.class)
class ManualGradingServiceTest {

    private static final Long CONTENT_ITEM_ID = 20L;
    private static final BigDecimal ASSIGNED_POINTS = new BigDecimal("50.00");
    private static final BigDecimal BASE_POINTS = new BigDecimal("40.00");
    private static final BigDecimal NEW_POINTS = new BigDecimal("30.00");
    private static final BigDecimal UPDATED_POINTS = new BigDecimal("45.00");
    private static final Long OTHER_CONTENT_ITEM_ID = 21L;
    private static final BigDecimal OTHER_POINTS = new BigDecimal("35.00");
    private static final String VALID_REASON = "Revision del enunciado";
    private static final Instant NOW = Instant.parse("2026-10-19T15:00:00Z");

    @Mock
    private EvaluationRepository evaluations;

    @Mock
    private EvaluationItemRepository details;

    @Mock
    private CorrectionEventWriter events;

    @Mock
    private GradeRectificationRepository rectifications;

    @Mock
    private IntegrityAnnulmentLiftService annulmentLifts;

    @Mock
    private RecalculationProcessor recalculations;

    private ManualGradingService service;

    @BeforeEach
    void buildService() {
        final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        // La consolidacion y la confirmacion son reales: lo que se prueba es como las combina updateScore.
        service = new ManualGradingService(evaluations, details, events, clock, new GradeConsolidator(),
                new GradeRevisionService(rectifications, mock(EvaluationRevisionRepository.class), details, events,
                        JsonMapper.builder().build(), clock),
                recalculations, annulmentLifts);
    }

    @Test
    @DisplayName("HU53/HU91 B2: una incompatibilidad sin resolver impide convertir la sugerencia con el maximo viejo")
    void suggestionCannotUseAnOldMaximumWhileAnotherManualScoreIsIncompatible() {
        final UUID id = UUID.randomUUID();
        final EvaluationEntity evaluation = EvaluationEntity.builder().id(id).status(EvaluationStatus.PENDING).build();
        when(evaluations.lockById(id)).thenReturn(Optional.of(evaluation));
        doThrow(new TheoryException(TheoryErrorCode.THEORY_RECALCULATION_MANUAL_REVIEW_REQUIRED, "requiere revision"))
                .when(recalculations).requireCompatible(evaluation);
        assertThatThrownBy(() -> service.recordSuggestedScore(id, CONTENT_ITEM_ID, null, true)).isInstanceOf(TheoryException.class);
        verify(recalculations).synchronize(evaluation);
        verifyNoInteractions(details, events);
    }

    @Test
    @DisplayName("D-J: sin motivo, en blanco o corto, el cambio de nota se acepta")
    void updateScoreAcceptsAnyReasonOrNone() {
        for (final String optionalReason : new String[] {null, "   ", "1234"}) {
            final UUID evaluationId = UUID.randomUUID();
            final EvaluationEntity evaluation = EvaluationEntity.builder()
                    .id(evaluationId)
                    .status(EvaluationStatus.FINAL)
                    .build();
            final EvaluationItemEntity item = new EvaluationItemEntity(
                    evaluationId, CONTENT_ITEM_ID, ASSIGNED_POINTS, BASE_POINTS);
            when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
            when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(item));

            final ManualGradingService.ManualCorrectionUpdate update = service.updateScore(
                    evaluationId, CONTENT_ITEM_ID, NEW_POINTS, optionalReason, "professor-1");

            assertThat(update.modified()).as("motivo '%s'", optionalReason).isTrue();
            assertThat(item.getPointsObtained()).isEqualByComparingTo(NEW_POINTS);
        }
    }

    @Test
    @DisplayName("HU34-CA2: motivo con 5 caracteres o mas es aceptado")
    void updateScoreAcceptsValidReasonWhenScoreChanges() {
        final UUID evaluationId = UUID.randomUUID();
        final EvaluationEntity evaluation = EvaluationEntity.builder()
                .id(evaluationId)
                .status(EvaluationStatus.FINAL)
                .build();
        final EvaluationItemEntity item = new EvaluationItemEntity(
                evaluationId, CONTENT_ITEM_ID, ASSIGNED_POINTS, BASE_POINTS);

        when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(item));

        final ManualGradingService.ManualCorrectionUpdate update = service.updateScore(
                evaluationId, CONTENT_ITEM_ID, UPDATED_POINTS, "12345", "professor-1");

        assertThat(update.modified()).isTrue();
        assertThat(update.previousPoints()).isEqualByComparingTo(BASE_POINTS);
        assertThat(item.getPointsObtained()).isEqualByComparingTo(UPDATED_POINTS);
    }

    @Test
    @DisplayName("D21: aceptar la sugerencia con score asienta score x el maximo vigente de la pregunta")
    void recordSuggestedScoreWeighsByTheAiScore() {
        final UUID evaluationId = UUID.randomUUID();
        final EvaluationEntity evaluation = EvaluationEntity.builder()
                .id(evaluationId)
                .status(EvaluationStatus.PENDING)
                .build();
        final EvaluationItemEntity item = new EvaluationItemEntity(evaluationId, CONTENT_ITEM_ID, ASSIGNED_POINTS, null);

        when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(item));

        final ManualGradingService.ManualCorrectionRecord record = service.recordSuggestedScore(
                evaluationId, CONTENT_ITEM_ID, 0.5, true);

        assertThat(record.pointsObtained()).isEqualByComparingTo("25.00");
        assertThat(item.getPointsObtained()).isEqualByComparingTo("25.00");
    }

    @Test
    @DisplayName("HU34-CA2: con misma nota no se exige motivo y no se modifica la evaluacion")
    void updateScoreWithSameScoreWithoutReasonSucceedsWithoutModification() {
        final UUID evaluationId = UUID.randomUUID();
        final EvaluationEntity evaluation = EvaluationEntity.builder()
                .id(evaluationId)
                .status(EvaluationStatus.FINAL)
                .build();
        final EvaluationItemEntity item = new EvaluationItemEntity(
                evaluationId, CONTENT_ITEM_ID, ASSIGNED_POINTS, BASE_POINTS);

        when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(item));

        final ManualGradingService.ManualCorrectionUpdate update = service.updateScore(
                evaluationId, CONTENT_ITEM_ID, BASE_POINTS, null, "professor-1");

        assertThat(update.modified()).isFalse();
        assertThat(update.previousPoints()).isEqualByComparingTo(BASE_POINTS);
        assertThat(update.pointsObtained()).isEqualByComparingTo(BASE_POINTS);
        assertThat(item.getPointsObtained()).isEqualByComparingTo(BASE_POINTS);
    }

    @Test
    @DisplayName("COR-01 / HU56: FULL_SCORE asienta el maximo leido bajo el lock y lo devuelve como puntaje final")
    void updateFullScoreUsesTheLockedMaximum() {
        final UUID evaluationId = UUID.randomUUID();
        final EvaluationEntity evaluation = EvaluationEntity.builder().id(evaluationId).status(EvaluationStatus.FINAL).build();
        final EvaluationItemEntity item = new EvaluationItemEntity(evaluationId, CONTENT_ITEM_ID, ASSIGNED_POINTS, BASE_POINTS);
        when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(item));

        final ManualGradingService.ManualCorrectionUpdate update = service.updateFullScore(
                evaluationId, CONTENT_ITEM_ID, VALID_REASON, "professor-1");

        assertThat(update.modified()).isTrue();
        assertThat(update.previousPoints()).isEqualByComparingTo(BASE_POINTS);
        assertThat(update.pointsObtained()).isEqualByComparingTo(ASSIGNED_POINTS);
        assertThat(item.getPointsObtained()).isEqualByComparingTo(ASSIGNED_POINTS);
    }

    @Test
    @DisplayName("COR-01 / HU56: FULL_SCORE sobre una pregunta que ya tiene el maximo no la modifica")
    void updateFullScoreOnAFullItemIsUnchanged() {
        final UUID evaluationId = UUID.randomUUID();
        final EvaluationEntity evaluation = EvaluationEntity.builder().id(evaluationId).status(EvaluationStatus.FINAL).build();
        final EvaluationItemEntity item = new EvaluationItemEntity(evaluationId, CONTENT_ITEM_ID, ASSIGNED_POINTS,
                ASSIGNED_POINTS);
        when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(item));

        final ManualGradingService.ManualCorrectionUpdate update = service.updateFullScore(
                evaluationId, CONTENT_ITEM_ID, null, "professor-1");

        assertThat(update.modified()).isFalse();
        assertThat(update.pointsObtained()).isEqualByComparingTo(ASSIGNED_POINTS);
        verifyNoInteractions(events);
    }

    @Test
    @DisplayName("HU34 - updateScore: evaluacion inexistente responde 404 sin leer el detalle")
    void updateScoreOnMissingEvaluationFailsWithNotFound() {
        final UUID evaluationId = UUID.randomUUID();
        when(evaluations.lockById(evaluationId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateScore(evaluationId, CONTENT_ITEM_ID, UPDATED_POINTS, VALID_REASON, "professor-1"))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ex.getReason()).isEqualTo("no existe la evaluacion");
                });

        verifyNoInteractions(details);
        verify(events, never()).write(any());
    }

    @Test
    @DisplayName("HU34 - updateScore: pregunta que no pertenece a la evaluacion responde 404")
    void updateScoreOnForeignQuestionFailsWithNotFound() {
        final UUID evaluationId = UUID.randomUUID();
        final EvaluationEntity evaluation = finalEvaluation(evaluationId);
        final EvaluationItemEntity item = new EvaluationItemEntity(
                evaluationId, CONTENT_ITEM_ID, ASSIGNED_POINTS, BASE_POINTS);
        when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(item));

        assertThatThrownBy(() -> service.updateScore(evaluationId, OTHER_CONTENT_ITEM_ID, UPDATED_POINTS, VALID_REASON, "professor-1"))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ex.getReason()).isEqualTo("la pregunta no pertenece a la evaluacion");
                });

        assertThat(item.getPointsObtained()).isEqualByComparingTo(BASE_POINTS);
        assertThat(evaluation.getGrade()).isNull();
        verify(events, never()).write(any());
    }

    @Test
    @DisplayName("HU34 - updateScore: pregunta todavia sin corregir responde 409 y no se asienta nada")
    void updateScoreOnUngradedQuestionFailsWithConflict() {
        final UUID evaluationId = UUID.randomUUID();
        final EvaluationEntity evaluation = finalEvaluation(evaluationId);
        final EvaluationItemEntity item = new EvaluationItemEntity(
                evaluationId, CONTENT_ITEM_ID, ASSIGNED_POINTS, null);
        when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(item));

        assertThatThrownBy(() -> service.updateScore(evaluationId, CONTENT_ITEM_ID, UPDATED_POINTS, VALID_REASON, "professor-1"))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(ex.getReason()).isEqualTo("la pregunta todavia no fue corregida");
                });

        assertThat(item.getPointsObtained()).isNull();
        assertThat(evaluation.getGrade()).isNull();
        verify(events, never()).write(any());
    }

    @ParameterizedTest(name = "puntaje {0}")
    @ValueSource(strings = {"-1.00", "50.01", "45.005"})
    @DisplayName("HU34 - updateScore: puntaje negativo, mayor al asignado o con mas de 2 decimales responde 400")
    void updateScoreWithOutOfRangePointsFailsWithBadRequest(final String invalidPoints) {
        final UUID evaluationId = UUID.randomUUID();
        final EvaluationEntity evaluation = finalEvaluation(evaluationId);
        final EvaluationItemEntity item = new EvaluationItemEntity(
                evaluationId, CONTENT_ITEM_ID, ASSIGNED_POINTS, BASE_POINTS);
        when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(item));

        assertThatThrownBy(() -> service.updateScore(
                evaluationId, CONTENT_ITEM_ID, new BigDecimal(invalidPoints), VALID_REASON, "professor-1"))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getReason()).isEqualTo(
                            "El puntaje manual debe estar entre cero y el asignado, con dos decimales");
                });

        assertThat(item.getPointsObtained()).isEqualByComparingTo(BASE_POINTS);
        assertThat(evaluation.getGrade()).isNull();
        verify(events, never()).write(any());
    }

    @Test
    @DisplayName("HU34 - updateScore: puntaje nulo con motivo valido responde 400")
    void updateScoreWithNullPointsFailsWithBadRequest() {
        final UUID evaluationId = UUID.randomUUID();
        final EvaluationEntity evaluation = finalEvaluation(evaluationId);
        final EvaluationItemEntity item = new EvaluationItemEntity(
                evaluationId, CONTENT_ITEM_ID, ASSIGNED_POINTS, BASE_POINTS);
        when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(item));

        assertThatThrownBy(() -> service.updateScore(evaluationId, CONTENT_ITEM_ID, null, VALID_REASON, "professor-1"))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(ex.getReason()).isEqualTo(
                            "El puntaje manual debe estar entre cero y el asignado, con dos decimales");
                });

        assertThat(item.getPointsObtained()).isEqualByComparingTo(BASE_POINTS);
        assertThat(evaluation.getGrade()).isNull();
        verify(events, never()).write(any());
    }

    @Test
    @DisplayName("HU34 - updateScore: al modificar la nota se recalcula la nota de la evaluacion sin emitir otro evento")
    void updateScoreRecalculatesGradeWithoutPublishingEvent() {
        final UUID evaluationId = UUID.randomUUID();
        final EvaluationEntity evaluation = finalEvaluation(evaluationId);
        final EvaluationItemEntity edited = new EvaluationItemEntity(
                evaluationId, CONTENT_ITEM_ID, ASSIGNED_POINTS, BASE_POINTS);
        final EvaluationItemEntity other = new EvaluationItemEntity(
                evaluationId, OTHER_CONTENT_ITEM_ID, ASSIGNED_POINTS, OTHER_POINTS);
        when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(edited, other));

        final ManualGradingService.ManualCorrectionUpdate update = service.updateScore(
                evaluationId, CONTENT_ITEM_ID, UPDATED_POINTS, VALID_REASON, "professor-1");

        assertThat(update.modified()).isTrue();
        assertThat(update.evaluation().getGrade()).isEqualByComparingTo("80.00");
        assertThat(update.evaluation().getGrade().scale()).isEqualTo(2);
        verify(events, never()).write(any());
    }

    @Test
    @DisplayName("HU34 - updateScore: si otra pregunta sigue pendiente la nota de la evaluacion no se consolida")
    void updateScoreKeepsGradeWhileAnotherQuestionIsPending() {
        final UUID evaluationId = UUID.randomUUID();
        final EvaluationEntity evaluation = EvaluationEntity.builder()
                .id(evaluationId)
                .status(EvaluationStatus.PENDING)
                .build();
        final EvaluationItemEntity edited = new EvaluationItemEntity(
                evaluationId, CONTENT_ITEM_ID, ASSIGNED_POINTS, BASE_POINTS);
        final EvaluationItemEntity pending = new EvaluationItemEntity(
                evaluationId, OTHER_CONTENT_ITEM_ID, ASSIGNED_POINTS, null);
        when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(edited, pending));

        final ManualGradingService.ManualCorrectionUpdate update = service.updateScore(
                evaluationId, CONTENT_ITEM_ID, UPDATED_POINTS, VALID_REASON, "professor-1");

        assertThat(update.modified()).isTrue();
        assertThat(edited.getPointsObtained()).isEqualByComparingTo(UPDATED_POINTS);
        assertThat(update.evaluation().getGrade()).isNull();
        verify(events, never()).write(any());
    }

    @Test
    @DisplayName("HU54 (contrato v0.4 §4.3): si el motor ya tiene la nota y el total cambia, se rectifica")
    void updateScoreRectifiesAGradeTheEngineAlreadyHas() {
        final UUID evaluationId = UUID.randomUUID();
        final EvaluationEntity evaluation = finalEvaluation(evaluationId);
        evaluation.setDeliveryId(UUID.randomUUID());
        evaluation.setGrade(new BigDecimal("75.00"));
        final EvaluationItemEntity edited = new EvaluationItemEntity(
                evaluationId, CONTENT_ITEM_ID, ASSIGNED_POINTS, BASE_POINTS);
        final EvaluationItemEntity other = new EvaluationItemEntity(
                evaluationId, OTHER_CONTENT_ITEM_ID, ASSIGNED_POINTS, OTHER_POINTS);
        when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(edited, other));
        when(rectifications.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.updateScore(evaluationId, CONTENT_ITEM_ID, UPDATED_POINTS, VALID_REASON, "professor-1");

        final ArgumentCaptor<GradeRectificationEntity> saved = ArgumentCaptor.forClass(GradeRectificationEntity.class);
        verify(rectifications).save(saved.capture());
        assertThat(saved.getValue().getPreviousGrade()).isEqualByComparingTo("75.00");
        assertThat(saved.getValue().getNewGrade()).isEqualByComparingTo("80.00");
        assertThat(saved.getValue().getActorId()).isEqualTo("professor-1");
        assertThat(saved.getValue().getReason()).isEqualTo(VALID_REASON);
        assertThat(evaluation.getGrade()).isEqualByComparingTo("80.00");
        assertThat(evaluation.getGradeRevision()).isEqualTo(2);
        verify(events).writeGradeRectified(eq(evaluation), any());
        verify(events, never()).write(any());
        // D26: corregir una pregunta levanta solo su anulacion por pregunta, en la misma transaccion.
        verify(annulmentLifts).liftQuestionByRectification(eq(evaluation), eq(CONTENT_ITEM_ID), any(), eq("professor-1"));
    }

    @Test
    @DisplayName("HU116 (D26): si la nota no cambia no hay rectificacion y no se levanta ninguna anulacion")
    void updateScoreWithTheSameTotalDoesNotLiftAnnulments() {
        final UUID evaluationId = UUID.randomUUID();
        final EvaluationEntity evaluation = finalEvaluation(evaluationId);
        evaluation.setDeliveryId(UUID.randomUUID());
        evaluation.setGrade(new BigDecimal("80.00"));
        final EvaluationItemEntity edited = new EvaluationItemEntity(
                evaluationId, CONTENT_ITEM_ID, ASSIGNED_POINTS, BASE_POINTS);
        final EvaluationItemEntity other = new EvaluationItemEntity(
                evaluationId, OTHER_CONTENT_ITEM_ID, ASSIGNED_POINTS, OTHER_POINTS);
        when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(edited, other));

        service.updateScore(evaluationId, CONTENT_ITEM_ID, UPDATED_POINTS, VALID_REASON, "professor-1");

        assertThat(evaluation.getGrade()).isEqualByComparingTo("80.00");
        assertThat(evaluation.getGradeRevision()).isEqualTo(1);
        verify(rectifications, never()).save(any());
        verify(annulmentLifts, never()).liftQuestionByRectification(any(), any(), any(), any());
    }

    @Test
    @DisplayName("O-6: corregir una pregunta con la nota total fijada a mano guarda el puntaje y conserva la nota")
    void updateScoreKeepsTheManualTotalGrade() {
        final UUID evaluationId = UUID.randomUUID();
        final EvaluationEntity evaluation = finalEvaluation(evaluationId);
        evaluation.setDeliveryId(UUID.randomUUID());
        evaluation.setGrade(new BigDecimal("90.00"));
        evaluation.setGradeRevision(2);
        final EvaluationItemEntity edited = new EvaluationItemEntity(
                evaluationId, CONTENT_ITEM_ID, ASSIGNED_POINTS, BASE_POINTS);
        final EvaluationItemEntity other = new EvaluationItemEntity(
                evaluationId, OTHER_CONTENT_ITEM_ID, ASSIGNED_POINTS, OTHER_POINTS);
        final GradeRectificationEntity manualTotal = GradeRectificationEntity.builder().id(UUID.randomUUID())
                .evaluationId(evaluationId).gradeRevision(2).origin(RectificationOrigin.TOTAL_ADJUSTMENT).build();
        when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(edited, other));
        when(rectifications.findByEvaluationIdAndGradeRevision(evaluationId, 2)).thenReturn(Optional.of(manualTotal));

        final ManualGradingService.ManualCorrectionUpdate update = service.updateScore(
                evaluationId, CONTENT_ITEM_ID, UPDATED_POINTS, VALID_REASON, "professor-1");

        assertThat(update.modified()).isTrue();
        assertThat(edited.getPointsObtained()).isEqualByComparingTo(UPDATED_POINTS);
        assertThat(evaluation.getGrade()).isEqualByComparingTo("90.00");
        assertThat(evaluation.getGradeRevision()).isEqualTo(2);
        verify(rectifications, never()).save(any());
        verify(events, never()).writeGradeRectified(any(), any());
    }

    @Test
    @DisplayName("HU54 (contrato v0.4 §4.3): una nota que el motor rechazo cambia solo en G04, sin rectificacion")
    void updateScoreOnARejectedDeliveryChangesOnlyTheLocalGrade() {
        final UUID evaluationId = UUID.randomUUID();
        final EvaluationEntity evaluation = finalEvaluation(evaluationId);
        evaluation.setGrade(new BigDecimal("75.00"));
        evaluation.setEngineRejectedAt(NOW);
        final EvaluationItemEntity edited = new EvaluationItemEntity(
                evaluationId, CONTENT_ITEM_ID, ASSIGNED_POINTS, BASE_POINTS);
        final EvaluationItemEntity other = new EvaluationItemEntity(
                evaluationId, OTHER_CONTENT_ITEM_ID, ASSIGNED_POINTS, OTHER_POINTS);
        when(evaluations.lockById(evaluationId)).thenReturn(Optional.of(evaluation));
        when(details.findByEvaluationId(evaluationId)).thenReturn(List.of(edited, other));

        service.updateScore(evaluationId, CONTENT_ITEM_ID, UPDATED_POINTS, VALID_REASON, "professor-1");

        assertThat(evaluation.getGrade()).isEqualByComparingTo("80.00");
        assertThat(evaluation.getGradeRevision()).isEqualTo(1);
        verifyNoInteractions(rectifications);
        verify(events, never()).writeGradeRectified(any(), any());
    }

    private static EvaluationEntity finalEvaluation(final UUID evaluationId) {
        return EvaluationEntity.builder()
                .id(evaluationId)
                .status(EvaluationStatus.FINAL)
                .build();
    }
}
