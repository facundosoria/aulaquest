package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CorrectionHandoffSettings;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * HU96: los plazos de una entrega que espera al profesor, contados desde el vencimiento de la HU82.
 *
 * <ul>
 *   <li>{@code engineDueAt}: la entrega mas las horas del motor. Despues el motor ya cerro el intento.</li>
 *   <li>{@code teacherDueAt}: {@code correctionDueAt - reviewWindow}, nunca antes de la entrega. Si el plazo
 *       del motor es tan corto que cae en la entrega, el traspaso a la IA es inmediato (decision de Leo,
 *       17/10).</li>
 *   <li>{@code preNoticeAt}: {@code teacherDueAt - preNotice}, solo si cae despues de la entrega; si no,
 *       no hay preaviso.</li>
 *   <li>{@code finalizeAt}: {@code correctionDueAt - finalizeLead}, nunca antes de {@code teacherDueAt}.
 *       Es el ultimo instante en que el profesor puede corregir y el momento en que el sistema asienta
 *       las sugerencias.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class CorrectionHandoffSchedule {

    /** Las ventanas de la HU96. */
    private final CorrectionHandoffSettings settings;

    /**
     * Calcula y guarda los plazos de la HU96 en una evaluacion que ya tiene su {@code correctionDueAt}.
     * Una evaluacion sin vencimiento (no espera al profesor) no cambia.
     *
     * @param evaluation  la evaluacion recien cerrada, con su {@code closedAt} y su {@code correctionDueAt}
     * @param engineHours el plazo obligatorio que Engine guardo al abrir el intento
     */
    public void apply(final EvaluationEntity evaluation, final Integer engineHours) {
        final Instant closedAt = evaluation.getClosedAt();
        final Instant correctionDueAt = evaluation.getCorrectionDueAt();
        if (closedAt == null || correctionDueAt == null) {
            return;
        }
        final Instant teacherDueAt = latest(closedAt, correctionDueAt.minus(settings.reviewWindow()));
        final Instant preNoticeAt = teacherDueAt.minus(settings.preNotice());
        evaluation.setEngineDueAt(closedAt.plus(Duration.ofHours(Objects.requireNonNull(engineHours,
                "correction_deadline_hours debe venir de Engine"))));
        evaluation.setTeacherDueAt(teacherDueAt);
        evaluation.setPreNoticeAt(preNoticeAt.isAfter(closedAt) ? preNoticeAt : null);
        evaluation.setFinalizeAt(latest(teacherDueAt, correctionDueAt.minus(settings.finalizeLead())));
    }

    private static Instant latest(final Instant first, final Instant second) {
        return first.isAfter(second) ? first : second;
    }
}
