package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradeRectificationEntity;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeRectificationRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** HU54 (contrato G04-Motor v0.4, §3 y §4.2): cuando un cambio de nota es una rectificacion. */
class GradeRevisionServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-19T15:10:00Z");
    private static final String REASON = "Actualizacion del criterio de correccion";
    private static final String ACTOR = "professor-1";

    private final GradeRectificationRepository rectifications = mock(GradeRectificationRepository.class);
    private final EvaluationRevisionRepository preparations = mock(EvaluationRevisionRepository.class);
    private final EvaluationItemRepository details = mock(EvaluationItemRepository.class);
    private final CorrectionEventWriter events = mock(CorrectionEventWriter.class);
    private final GradeRevisionService service = new GradeRevisionService(rectifications, preparations, details, events,
            JsonMapper.builder().build(), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    @DisplayName("O-6 / HU53: solo el origen de la ultima revision identifica una nota total manual vigente")
    void lastRectificationOriginIdentifiesManualTotalGrade() {
        final EvaluationEntity evaluation = graded("80.00");
        evaluation.setGradeRevision(2);
        when(rectifications.findByEvaluationIdAndGradeRevision(evaluation.getId(), 2)).thenReturn(
                Optional.of(GradeRectificationEntity.builder()
                        .origin(RectificationOrigin.TOTAL_ADJUSTMENT).build()));

        assertThat(service.hasManualTotalGrade(evaluation)).isTrue();

        evaluation.setGradeRevision(3);
        assertThat(service.hasManualTotalGrade(evaluation)).isFalse();
    }

    @Test
    @DisplayName("O-6 / HU53: elegir la calculada con la misma nota saca la autoridad al profesor sin rectificar")
    void aCalculatedChoiceOnTheCurrentRevisionIsNotAManualTotalGrade() {
        final EvaluationEntity evaluation = graded("80.00");
        evaluation.setGradeRevision(2);
        when(rectifications.findByEvaluationIdAndGradeRevision(evaluation.getId(), 2)).thenReturn(
                Optional.of(GradeRectificationEntity.builder()
                        .origin(RectificationOrigin.TOTAL_ADJUSTMENT).build()));
        when(preparations.existsCalculatedChoice(evaluation.getId(), 2)).thenReturn(true);

        assertThat(service.isManuallyAdjusted(evaluation)).isFalse();
        assertThat(service.hasManualTotalGrade(evaluation)).isFalse();
        verify(rectifications, never()).save(any());
    }

    @Test
    @DisplayName("HU54 CA2 (contrato v0.4 §8): 60,00 -> 80,50 crea la revision 2 con su asiento y su evento")
    void aChangedGradeIsRectified() {
        final EvaluationEntity evaluation = graded("60.00");
        when(rectifications.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(details.findByEvaluationId(evaluation.getId())).thenReturn(List.of(
                new EvaluationItemEntity(evaluation.getId(), 7L, new BigDecimal("100.00"), new BigDecimal("80.50"))));

        final GradeRevisionService.GradeConfirmation result = service.confirm(evaluation, change("80.5"));

        final ArgumentCaptor<GradeRectificationEntity> saved = ArgumentCaptor.forClass(GradeRectificationEntity.class);
        verify(rectifications).save(saved.capture());
        final GradeRectificationEntity row = saved.getValue();
        assertThat(result.outcome()).isEqualTo(GradeRevisionService.Outcome.RECTIFIED);
        assertThat(result.gradeRevision()).isEqualTo(2);
        assertThat(result.auditId()).isEqualTo(row.getId());
        assertThat(row.getGradeRevision()).isEqualTo(2);
        assertThat(row.getPreviousGrade()).isEqualByComparingTo("60.00");
        assertThat(row.getNewGrade()).isEqualByComparingTo("80.50");
        assertThat(row.getNewGrade().scale()).isEqualTo(2);
        assertThat(row.getOrigin()).isEqualTo(RectificationOrigin.RECALCULATION);
        assertThat(row.getReason()).isEqualTo(REASON);
        assertThat(row.getActorId()).isEqualTo(ACTOR);
        assertThat(row.getRectifiedAt()).isEqualTo(NOW);
        assertThat(row.getItemsSnapshot())
                .isEqualTo("[{\"content_item_id\":7,\"points_assigned\":100.00,\"points_obtained\":80.50}]");
        assertThat(evaluation.getGrade()).isEqualByComparingTo("80.50");
        assertThat(evaluation.getGradeRevision()).isEqualTo(2);
        verify(events).writeGradeRectified(evaluation, row);
    }

    @Test
    @DisplayName("HU54 CA1 (contrato v0.4 §3.1): 60 y 60,00 son la misma nota: sin revision, asiento ni evento")
    void theSameGradeIsNotARectification() {
        final EvaluationEntity evaluation = graded("60.00");

        final GradeRevisionService.GradeConfirmation result = service.confirm(evaluation, change("60"));

        assertThat(result.outcome()).isEqualTo(GradeRevisionService.Outcome.UNCHANGED);
        assertThat(result.gradeRevision()).isEqualTo(1);
        assertThat(result.auditId()).isNull();
        verifyNoInteractions(rectifications, events);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({"80.00,40.00", "40.00,80.00"})
    @DisplayName("D23 / HU54: la rectificacion cruza el aprobado en los dos sentidos y emite el evento")
    void aGradeCanCrossThePassingThresholdInEitherDirection(final String previous, final String next) {
        final EvaluationEntity evaluation = graded(previous);
        when(rectifications.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(details.findByEvaluationId(evaluation.getId())).thenReturn(List.of());

        final GradeRevisionService.GradeConfirmation result = service.confirm(evaluation, change(next));

        assertThat(result.outcome()).isEqualTo(GradeRevisionService.Outcome.RECTIFIED);
        assertThat(evaluation.getGrade()).isEqualByComparingTo(next);
        final ArgumentCaptor<GradeRectificationEntity> row = ArgumentCaptor.forClass(GradeRectificationEntity.class);
        verify(rectifications).save(row.capture());
        assertThat(row.getValue().getPreviousGrade()).isEqualByComparingTo(previous);
        assertThat(row.getValue().getNewGrade()).isEqualByComparingTo(next);
        verify(events).writeGradeRectified(evaluation, row.getValue());
    }

    @Test
    @DisplayName("HU54 (contrato v0.4 §6): 60 -> 80 -> 60 son dos revisiones distintas, no un duplicado")
    void goingBackToAPreviousGradeIsANewRevision() {
        final EvaluationEntity evaluation = graded("60.00");
        when(rectifications.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.confirm(evaluation, change("80.00"));
        final GradeRevisionService.GradeConfirmation back = service.confirm(evaluation, change("60.00"));

        assertThat(back.outcome()).isEqualTo(GradeRevisionService.Outcome.RECTIFIED);
        assertThat(back.gradeRevision()).isEqualTo(3);
        assertThat(evaluation.getGrade()).isEqualByComparingTo("60.00");
        verify(events, times(2)).writeGradeRectified(any(), any());
    }

    @Test
    @DisplayName("HU54 (contrato v0.4 §4.3): sin nota en el motor no hay nada que rectificar")
    void aPendingEvaluationIsNotRectified() {
        final EvaluationEntity evaluation = graded("60.00");
        evaluation.setStatus(EvaluationStatus.PENDING);

        final GradeRevisionService.GradeConfirmation result = service.confirm(evaluation, change("80.00"));

        assertThat(result.outcome()).isEqualTo(GradeRevisionService.Outcome.NOT_FINAL);
        assertThat(evaluation.getGrade()).isEqualByComparingTo("60.00");
        verifyNoInteractions(rectifications, events);
    }

    @Test
    @DisplayName("HU82/HU54: una nota que el motor ya vencio por su cuenta no se rectifica")
    void aGradeTheEngineExpiredIsNotRectified() {
        final EvaluationEntity evaluation = graded("60.00");
        evaluation.setEngineExpiredAt(NOW);

        assertThat(service.confirm(evaluation, change("80.00")).outcome())
                .isEqualTo(GradeRevisionService.Outcome.NOT_FINAL);
        verifyNoInteractions(rectifications, events);
    }

    @Test
    @DisplayName("HU102/HU54: una entrega que el motor rechazo no se rectifica")
    void aRejectedDeliveryIsNotRectified() {
        final EvaluationEntity evaluation = graded("60.00");
        evaluation.setEngineRejectedAt(NOW);

        assertThat(service.confirm(evaluation, change("80.00")).outcome())
                .isEqualTo(GradeRevisionService.Outcome.NOT_FINAL);
        verify(events, never()).writeGradeRectified(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "100.01", "80.505"})
    @DisplayName("HU54 (contrato v0.4 §3.1): una nota fuera de rango o con mas de dos decimales no se redondea")
    void rejectsAGradeOutOfRange(final String grade) {
        final EvaluationEntity evaluation = graded("60.00");

        assertThatThrownBy(() -> service.confirm(evaluation, change(grade)))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(rectifications, events);
    }

    @Test
    @DisplayName("HU54 (contrato v0.4 §5.2): el motivo y el actor son obligatorios")
    void requiresReasonAndActor() {
        final EvaluationEntity evaluation = graded("60.00");

        assertThatThrownBy(() -> service.confirm(evaluation, new GradeRevisionService.GradeChange(
                new BigDecimal("80.00"), RectificationOrigin.MANUAL_UPDATE, " ", ACTOR, null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.confirm(evaluation, new GradeRevisionService.GradeChange(
                new BigDecimal("80.00"), RectificationOrigin.MANUAL_UPDATE, REASON, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(rectifications, events);
    }

    @ParameterizedTest
    @EnumSource(RectificationOrigin.class)
    @DisplayName("HU54 T10: ningun origen puede confirmar un motivo de mas de 2000 caracteres")
    void oversizedReasonLeavesNoRevisionOrEvent(final RectificationOrigin origin) {
        final EvaluationEntity evaluation = graded("60.00");

        assertThatThrownBy(() -> service.confirm(evaluation, new GradeRevisionService.GradeChange(
                new BigDecimal("80.00"), origin, "😀".repeat(2001), ACTOR, null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("2000");

        assertThat(evaluation.getGrade()).isEqualByComparingTo("60.00");
        assertThat(evaluation.getGradeRevision()).isEqualTo(1);
        verifyNoInteractions(rectifications, details, events);
    }

    @ParameterizedTest
    @EnumSource(RectificationOrigin.class)
    @DisplayName("HU54 T10: todos los origenes conservan exactamente un motivo Unicode de 2000 caracteres")
    void maximumReasonIsConfirmedWithoutTruncation(final RectificationOrigin origin) {
        final EvaluationEntity evaluation = graded("60.00");
        final String reason = "😀".repeat(2000);
        when(rectifications.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(details.findByEvaluationId(evaluation.getId())).thenReturn(List.of());

        service.confirm(evaluation, new GradeRevisionService.GradeChange(
                new BigDecimal("80.00"), origin, reason, ACTOR, null));

        final ArgumentCaptor<GradeRectificationEntity> saved = ArgumentCaptor.forClass(GradeRectificationEntity.class);
        verify(rectifications).save(saved.capture());
        assertThat(saved.getValue().getReason()).isEqualTo(reason);
        verify(events).writeGradeRectified(evaluation, saved.getValue());
    }

    private static EvaluationEntity graded(final String grade) {
        return EvaluationEntity.builder()
                .id(UUID.randomUUID())
                .deliveryId(UUID.randomUUID())
                .status(EvaluationStatus.FINAL)
                .grade(new BigDecimal(grade))
                .build();
    }

    private static GradeRevisionService.GradeChange change(final String grade) {
        return new GradeRevisionService.GradeChange(new BigDecimal(grade), RectificationOrigin.RECALCULATION, REASON,
                ACTOR, UUID.randomUUID());
    }
}
