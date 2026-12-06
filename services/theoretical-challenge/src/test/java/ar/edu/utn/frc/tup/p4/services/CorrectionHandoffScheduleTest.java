package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.ManualCorrectionDeadline;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU96 - Los plazos del profesor se cuentan por evaluacion desde el vencimiento de la HU82.
 */
class CorrectionHandoffScheduleTest {

    private static final Instant CLOSED = Instant.parse("2026-10-20T12:00:00Z");

    private final ManualCorrectionDeadline deadline = new ManualCorrectionDeadline(Duration.ofHours(1),
            Duration.ofHours(12), 200);

    private final CorrectionHandoffSchedule schedule = new CorrectionHandoffSchedule(HandoffTestSettings.defaults());

    @Test
    @DisplayName("HU96 - con el plazo de Engine: plazo del profesor a las 48 h, preaviso a las 24 h y cierre a las 70:50 h")
    void defaultEngineWindow() {
        final EvaluationEntity evaluation = closedWith(72);

        assertThat(evaluation.getCorrectionDueAt()).isEqualTo(CLOSED.plus(Duration.ofHours(71)));
        assertThat(evaluation.getEngineDueAt()).isEqualTo(CLOSED.plus(Duration.ofHours(72)));
        assertThat(evaluation.getTeacherDueAt()).isEqualTo(CLOSED.plus(Duration.ofHours(48)));
        assertThat(evaluation.getPreNoticeAt()).isEqualTo(CLOSED.plus(Duration.ofHours(24)));
        assertThat(evaluation.getFinalizeAt()).isEqualTo(CLOSED.plus(Duration.ofHours(71)).minus(Duration.ofMinutes(10)));
    }

    @Test
    @DisplayName("HU96 - con un plazo del motor corto el traspaso es inmediato y no hay preaviso (decision de Leo)")
    void shortEngineWindowHandsOffImmediately() {
        final EvaluationEntity evaluation = closedWith(10);

        assertThat(evaluation.getTeacherDueAt()).isEqualTo(CLOSED);
        assertThat(evaluation.getPreNoticeAt()).isNull();
        assertThat(evaluation.getEngineDueAt()).isEqualTo(CLOSED.plus(Duration.ofHours(10)));
        assertThat(evaluation.getFinalizeAt()).isEqualTo(CLOSED.plus(Duration.ofHours(9)).minus(Duration.ofMinutes(10)));
    }

    @Test
    @DisplayName("HU96 - si el preaviso caeria antes de la entrega, no hay preaviso pero si plazo propio")
    void noPreNoticeWhenItWouldFallBeforeDelivery() {
        final EvaluationEntity evaluation = closedWith(40);

        assertThat(evaluation.getTeacherDueAt()).isEqualTo(CLOSED.plus(Duration.ofHours(16)));
        assertThat(evaluation.getPreNoticeAt()).isNull();
    }

    @Test
    @DisplayName("HU96 - con el plazo minimo del motor (1 h) el traspaso es inmediato y el cierre queda antes del vencimiento")
    void minimumEngineWindow() {
        final EvaluationEntity evaluation = closedWith(1);

        assertThat(evaluation.getCorrectionDueAt()).isEqualTo(CLOSED.plus(Duration.ofHours(1)));
        assertThat(evaluation.getTeacherDueAt()).isEqualTo(CLOSED);
        assertThat(evaluation.getFinalizeAt()).isEqualTo(CLOSED.plus(Duration.ofMinutes(50)));
    }

    @Test
    @DisplayName("HU96 - una entrega que no espera al profesor no recibe plazos")
    void ignoresEvaluationsWithoutDeadline() {
        final EvaluationEntity evaluation = EvaluationEntity.builder().closedAt(CLOSED).build();

        schedule.apply(evaluation, null);

        assertThat(evaluation.getTeacherDueAt()).isNull();
        assertThat(evaluation.getFinalizeAt()).isNull();
        assertThat(evaluation.getEngineDueAt()).isNull();
    }

    private EvaluationEntity closedWith(final Integer engineHours) {
        final EvaluationEntity evaluation = EvaluationEntity.builder().closedAt(CLOSED)
                .correctionDueAt(deadline.dueAt(CLOSED, engineHours)).build();
        schedule.apply(evaluation, engineHours);
        return evaluation;
    }
}
