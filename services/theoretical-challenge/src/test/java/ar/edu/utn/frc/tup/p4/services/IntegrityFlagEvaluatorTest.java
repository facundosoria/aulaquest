package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.IntegrityThresholds;
import ar.edu.utn.frc.tup.p4.entities.AttemptTelemetryEventEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagEntity;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagCode;
import ar.edu.utn.frc.tup.p4.models.TelemetryEventType;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTelemetryEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** HU113 CA4: verifica cada regla de integridad en su umbral y justo por debajo. */
@ExtendWith(MockitoExtension.class)
class IntegrityFlagEvaluatorTest {
    private static final UUID ATTEMPT_ID = UUID.fromString("01f0f000-0000-7000-8000-000000000001");
    private static final UUID EVALUATION_ID = UUID.fromString("01f0f000-0000-7000-8000-000000000002");
    private static final Long ITEM_VERSION_ID = 812L;
    private static final Instant BASE = Instant.parse("2026-10-21T14:00:00Z");
    private static final IntegrityThresholds THRESHOLDS = new IntegrityThresholds(50, 80, 0.2, 15, 2, 10, 15);
    @Mock private AttemptTelemetryEventRepository events;
    @Mock private IntegrityFlagRepository flags;
    @Mock private EvaluationRepository evaluations;
    private IntegrityFlagEvaluator evaluator;

    @BeforeEach
    void setUp() {
        evaluator = new IntegrityFlagEvaluator(events, flags, THRESHOLDS, JsonMapper.builder().build(),
                Clock.fixed(BASE, ZoneOffset.UTC), evaluations);
        lenient().when(flags.existsActive(any(), anyLong(), any())).thenReturn(false);
    }

    @Test
    @DisplayName("HU113 CA4 y BDD1: las reglas disparan al alcanzar umbrales tras salir y pegar")
    void allRulesTriggerAtTheirConfiguredThresholds() {
        when(events.findActiveByAttemptId(ATTEMPT_ID)).thenReturn(List.of(
                event(1, TelemetryEventType.VISIBILITY_HIDDEN, BASE, ITEM_VERSION_ID, "{}"),
                event(2, TelemetryEventType.VISIBILITY_VISIBLE, BASE.plusSeconds(40), ITEM_VERSION_ID, "{}"),
                event(3, TelemetryEventType.PASTE, BASE.plusSeconds(43), ITEM_VERSION_ID,
                        "{\"length\":600,\"internal\":false}"),
                event(4, TelemetryEventType.INPUT_DELTA, BASE.plusSeconds(44), ITEM_VERSION_ID,
                        "{\"inserted\":80,\"deleted\":0,\"keystrokes\":15,\"window_ms\":1000}"),
                event(5, TelemetryEventType.COPY, BASE.plusSeconds(45), ITEM_VERSION_ID,
                        "{\"length\":20,\"from_statement\":true}"),
                event(6, TelemetryEventType.INPUT_DELTA, BASE.plusSeconds(46), ITEM_VERSION_ID,
                        "{\"inserted\":40,\"deleted\":0,\"keystrokes\":40,\"window_ms\":1000}")));

        evaluator.evaluate(ATTEMPT_ID, EVALUATION_ID);

        final ArgumentCaptor<IntegrityFlagEntity> saved = ArgumentCaptor.forClass(IntegrityFlagEntity.class);
        verify(flags, times(6)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(flag -> flag.getCode())
                .containsExactlyInAnyOrder(IntegrityFlagCode.EXTERNAL_PASTE, IntegrityFlagCode.INSERTION_BURST,
                        IntegrityFlagCode.LEFT_EXAM, IntegrityFlagCode.ANSWER_AFTER_LEAVING,
                        IntegrityFlagCode.STATEMENT_COPIED, IntegrityFlagCode.TYPING_TOO_FAST);
        assertThat(saved.getAllValues()).allSatisfy(flag -> {
            assertThat(flag.getEvaluationId()).isEqualTo(EVALUATION_ID);
            assertThat(flag.getStatus().name()).isEqualTo("OPEN");
            assertThat(flag.getSeverity().name()).isEqualTo("REVIEW");
        });
        assertThat(saved.getAllValues().stream().filter(flag -> flag.getCode() == IntegrityFlagCode.LEFT_EXAM)
                .findFirst().orElseThrow().getEvidence()).contains("event_ids", "seqs", "1", "2");
    }

    @Test
    @DisplayName("HU113 CA4: justo debajo o exactamente en el límite estricto no crea alertas")
    void rulesDoNotTriggerBelowOrAtStrictThresholds() {
        evaluator = new IntegrityFlagEvaluator(events, flags, new IntegrityThresholds(50, 80, 0.2, 15, 2, 10, 40),
                JsonMapper.builder().build(), Clock.fixed(BASE, ZoneOffset.UTC), evaluations);
        when(events.findActiveByAttemptId(ATTEMPT_ID)).thenReturn(List.of(
                event(1, TelemetryEventType.VISIBILITY_HIDDEN, BASE, ITEM_VERSION_ID, "{}"),
                event(2, TelemetryEventType.VISIBILITY_VISIBLE, BASE.plusSeconds(14), ITEM_VERSION_ID, "{}"),
                event(3, TelemetryEventType.PASTE, BASE.plusSeconds(15), ITEM_VERSION_ID,
                        "{\"length\":49,\"internal\":false}"),
                event(4, TelemetryEventType.INPUT_DELTA, BASE.plusSeconds(16), ITEM_VERSION_ID,
                        "{\"inserted\":80,\"deleted\":0,\"keystrokes\":16,\"window_ms\":2000}"),
                event(5, TelemetryEventType.INPUT_DELTA, BASE.plusSeconds(17), ITEM_VERSION_ID,
                        "{\"inserted\":80,\"deleted\":0,\"keystrokes\":80,\"window_ms\":2000}"),
                event(6, TelemetryEventType.COPY, BASE.plusSeconds(18), ITEM_VERSION_ID,
                        "{\"length\":20,\"from_statement\":false}")));

        evaluator.evaluate(ATTEMPT_ID, EVALUATION_ID);

        verify(flags, never()).save(any());
    }

    @Test
    @DisplayName("HU113 CA4 y BDD2: escribir normalmente sin salir no genera alertas")
    void typingExactlyAtTheThresholdDoesNotTrigger() {
        when(events.findActiveByAttemptId(ATTEMPT_ID)).thenReturn(List.of(event(1, TelemetryEventType.INPUT_DELTA,
                BASE, ITEM_VERSION_ID, "{\"inserted\":30,\"deleted\":0,\"keystrokes\":30,\"window_ms\":2000}")));

        evaluator.evaluate(ATTEMPT_ID, EVALUATION_ID);

        verify(flags, never()).save(any());
    }

    @Test
    @DisplayName("HU113 CA3: un evento ilegible se saltea y no impide cerrar la entrega")
    void unreadableEventIsSkippedWithoutFailingTheClosure() {
        when(events.findActiveByAttemptId(ATTEMPT_ID)).thenReturn(List.of(
                event(1, TelemetryEventType.PASTE, BASE, ITEM_VERSION_ID, "{no es json"),
                event(2, TelemetryEventType.COPY, BASE.plusSeconds(1), ITEM_VERSION_ID,
                        "{\"length\":20,\"from_statement\":true}")));

        evaluator.evaluate(ATTEMPT_ID, EVALUATION_ID);

        final ArgumentCaptor<IntegrityFlagEntity> saved = ArgumentCaptor.forClass(IntegrityFlagEntity.class);
        verify(flags).save(saved.capture());
        assertThat(saved.getValue().getCode()).isEqualTo(IntegrityFlagCode.STATEMENT_COPIED);
    }

    @Test
    @DisplayName("HU113 CA4: salir 9 segundos y pegar al volver genera ANSWER_AFTER_LEAVING aunque no llegue a LEFT_EXAM")
    void shortDepartureFollowedByPasteTriggersAnswerAfterLeaving() {
        when(events.findActiveByAttemptId(ATTEMPT_ID)).thenReturn(List.of(
                event(1, TelemetryEventType.VISIBILITY_HIDDEN, BASE, ITEM_VERSION_ID, "{}"),
                event(2, TelemetryEventType.VISIBILITY_VISIBLE, BASE.plusSeconds(9), ITEM_VERSION_ID, "{}"),
                event(3, TelemetryEventType.PASTE, BASE.plusMillis(10_700), ITEM_VERSION_ID,
                        "{\"length\":203,\"internal\":false}")));

        evaluator.evaluate(ATTEMPT_ID, EVALUATION_ID);

        final ArgumentCaptor<IntegrityFlagEntity> saved = ArgumentCaptor.forClass(IntegrityFlagEntity.class);
        verify(flags, times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(IntegrityFlagEntity::getCode)
                .containsExactlyInAnyOrder(IntegrityFlagCode.EXTERNAL_PASTE, IntegrityFlagCode.ANSWER_AFTER_LEAVING);
    }

    @Test
    @DisplayName("HU113 CA4: una salida de menos de 2 segundos no genera ANSWER_AFTER_LEAVING")
    void departureBelowTwoSecondsDoesNotTriggerAnswerAfterLeaving() {
        when(events.findActiveByAttemptId(ATTEMPT_ID)).thenReturn(List.of(
                event(1, TelemetryEventType.WINDOW_BLUR, BASE, ITEM_VERSION_ID, "{}"),
                event(2, TelemetryEventType.WINDOW_FOCUS, BASE.plusMillis(1_999), ITEM_VERSION_ID, "{}"),
                event(3, TelemetryEventType.PASTE, BASE.plusSeconds(3), ITEM_VERSION_ID,
                        "{\"length\":203,\"internal\":false}")));

        evaluator.evaluate(ATTEMPT_ID, EVALUATION_ID);

        final ArgumentCaptor<IntegrityFlagEntity> saved = ArgumentCaptor.forClass(IntegrityFlagEntity.class);
        verify(flags).save(saved.capture());
        assertThat(saved.getValue().getCode()).isEqualTo(IntegrityFlagCode.EXTERNAL_PASTE);
    }

    @Test
    @DisplayName("HU113 CA4: un pegado 11 segundos después del regreso no genera ANSWER_AFTER_LEAVING")
    void answerAfterLeavingDoesNotTriggerOutsideTheTenSecondWindow() {
        when(events.findActiveByAttemptId(ATTEMPT_ID)).thenReturn(List.of(
                event(1, TelemetryEventType.VISIBILITY_HIDDEN, BASE, ITEM_VERSION_ID, "{}"),
                event(2, TelemetryEventType.VISIBILITY_VISIBLE, BASE.plusSeconds(15), ITEM_VERSION_ID, "{}"),
                event(3, TelemetryEventType.PASTE, BASE.plusSeconds(26), ITEM_VERSION_ID,
                        "{\"length\":50,\"internal\":false}")));

        evaluator.evaluate(ATTEMPT_ID, EVALUATION_ID);

        final ArgumentCaptor<IntegrityFlagEntity> saved = ArgumentCaptor.forClass(IntegrityFlagEntity.class);
        verify(flags, times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(IntegrityFlagEntity::getCode)
                .containsExactlyInAnyOrder(IntegrityFlagCode.LEFT_EXAM, IntegrityFlagCode.EXTERNAL_PASTE)
                .doesNotContain(IntegrityFlagCode.ANSWER_AFTER_LEAVING);
    }

    @Test
    @DisplayName("QA H-05: un pegado o una insercion sin teclas no es tipeo demasiado rapido")
    void pastedOrKeylessInsertionIsNotTypingTooFast() {
        when(events.findActiveByAttemptId(ATTEMPT_ID)).thenReturn(List.of(
                event(1, TelemetryEventType.PASTE, BASE, ITEM_VERSION_ID, "{\"length\":30,\"internal\":true}"),
                event(2, TelemetryEventType.INPUT_DELTA, BASE.plusMillis(100), ITEM_VERSION_ID,
                        "{\"inserted\":30,\"deleted\":0,\"keystrokes\":0,\"window_ms\":500}"),
                event(3, TelemetryEventType.INPUT_DELTA, BASE.plusSeconds(5), ITEM_VERSION_ID,
                        "{\"inserted\":45,\"deleted\":0,\"keystrokes\":10,\"window_ms\":1000}")));

        evaluator.evaluate(ATTEMPT_ID, EVALUATION_ID);

        verify(flags, never()).save(any());
    }

    @Test
    @DisplayName("QA H-06: salir y entregar afuera mide la salida hasta el cierre de la entrega")
    void departureWithoutReturnLastsUntilTheClosure() {
        when(events.findActiveByAttemptId(ATTEMPT_ID)).thenReturn(List.of(
                event(1, TelemetryEventType.INPUT_DELTA, BASE, ITEM_VERSION_ID,
                        "{\"inserted\":5,\"deleted\":0,\"keystrokes\":5,\"window_ms\":1000}"),
                event(2, TelemetryEventType.WINDOW_BLUR, BASE.plusSeconds(10), ITEM_VERSION_ID, "{}")));
        when(evaluations.findById(EVALUATION_ID)).thenReturn(Optional.of(closedAt(BASE.plusSeconds(25))));

        evaluator.evaluate(ATTEMPT_ID, EVALUATION_ID);

        final ArgumentCaptor<IntegrityFlagEntity> saved = ArgumentCaptor.forClass(IntegrityFlagEntity.class);
        verify(flags).save(saved.capture());
        assertThat(saved.getValue().getCode()).isEqualTo(IntegrityFlagCode.LEFT_EXAM);
        assertThat(saved.getValue().getEvidence()).contains("\"seqs\":[2]");
    }

    @Test
    @DisplayName("QA H-06: una salida sin vuelta mas corta que el umbral, o seguida de otro hecho, no alerta")
    void shortOrInterruptedDepartureWithoutReturnDoesNotTrigger() {
        when(events.findActiveByAttemptId(ATTEMPT_ID)).thenReturn(List.of(
                event(1, TelemetryEventType.WINDOW_BLUR, BASE, ITEM_VERSION_ID, "{}"),
                event(2, TelemetryEventType.INPUT_DELTA, BASE.plusSeconds(1), ITEM_VERSION_ID,
                        "{\"inserted\":5,\"deleted\":0,\"keystrokes\":5,\"window_ms\":1000}"),
                event(3, TelemetryEventType.VISIBILITY_HIDDEN, BASE.plusSeconds(30), ITEM_VERSION_ID, "{}")));
        when(evaluations.findById(EVALUATION_ID)).thenReturn(Optional.of(closedAt(BASE.plusSeconds(44))));

        evaluator.evaluate(ATTEMPT_ID, EVALUATION_ID);

        verify(flags, never()).save(any());
    }

    @Test
    @DisplayName("QA H-06: una captura de fondo o una salida sin pregunta despues de salir no anulan LEFT_EXAM")
    void departureWithoutReturnIgnoresTrailingSnapshotsAndQuestionlessDepartures() {
        when(events.findActiveByAttemptId(ATTEMPT_ID)).thenReturn(List.of(
                event(1, TelemetryEventType.INPUT_DELTA, BASE, ITEM_VERSION_ID,
                        "{\"inserted\":5,\"deleted\":0,\"keystrokes\":5,\"window_ms\":1000}"),
                event(2, TelemetryEventType.VISIBILITY_HIDDEN, BASE.plusSeconds(10), ITEM_VERSION_ID, "{}"),
                event(3, TelemetryEventType.ANSWER_SNAPSHOT, BASE.plusSeconds(12), ITEM_VERSION_ID,
                        "{\"text\":\"hola\"}"),
                event(4, TelemetryEventType.WINDOW_BLUR, BASE.plusSeconds(13), null, "{}")));
        when(evaluations.findById(EVALUATION_ID)).thenReturn(Optional.of(closedAt(BASE.plusSeconds(25))));

        evaluator.evaluate(ATTEMPT_ID, EVALUATION_ID);

        final ArgumentCaptor<IntegrityFlagEntity> saved = ArgumentCaptor.forClass(IntegrityFlagEntity.class);
        verify(flags).save(saved.capture());
        assertThat(saved.getValue().getCode()).isEqualTo(IntegrityFlagCode.LEFT_EXAM);
        assertThat(saved.getValue().getEvidence()).contains("\"seqs\":[2]");
    }

    private static EvaluationEntity closedAt(final Instant closedAt) {
        final EvaluationEntity evaluation = new EvaluationEntity();
        evaluation.setClosedAt(closedAt);
        return evaluation;
    }

    private static AttemptTelemetryEventEntity event(final long sequence, final TelemetryEventType type,
                                                      final Instant at, final Long itemVersionId, final String data) {
        return new AttemptTelemetryEventEntity(ATTEMPT_ID, sequence, type, at, at,
                itemVersionId, data);
    }
}
