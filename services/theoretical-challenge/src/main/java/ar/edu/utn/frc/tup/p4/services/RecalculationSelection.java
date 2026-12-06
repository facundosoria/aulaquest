package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;

/**
 * HU53 y HU51 (CI-66): que entregas toma el recalculo de una edicion.
 *
 * <p>Una sola regla para el registro del recalculo ({@link RecalculationRecorder}, que trabaja con la entidad) y
 * para la vista del impacto ({@code RecalculationImpactEstimator}, que lee columnas sueltas): si cada uno tuviera
 * la suya, el N del aviso podria dejar de coincidir con el que despues se recalcula (revision del PR #112).</p>
 */
public final class RecalculationSelection {

    private RecalculationSelection() {
    }

    /**
     * Si el recalculo todavia puede corregir la entrega: viva, el motor no la vencio ni la rechazo, y esta
     * pendiente o tiene una nota recuperable. Los cierres sin nota no se reabren.
     *
     * @param deleted          si la entrega esta dada de baja
     * @param status           su estado ({@link EvaluationStatus})
     * @param grade            su nota, o {@code null}
     * @param engineExpiredAt  si el motor vencio la correccion
     * @param engineRejectedAt si el motor rechazo la entrega
     * @return si el recalculo la tomaria
     */
    public static boolean eligible(final boolean deleted, final String status, final BigDecimal grade,
                                   final Instant engineExpiredAt, final Instant engineRejectedAt) {
        if (deleted || engineExpiredAt != null || engineRejectedAt != null) {
            return false;
        }
        // Pendiente, o la misma condicion que EvaluationEntity.hasRecoverableGrade con los cierres del motor ya
        // descartados.
        return EvaluationStatus.PENDING.equals(status) || !EvaluationStatus.EXPIRED.equals(status) && grade != null;
    }

    /**
     * Si la edicion toca la entrega: no esta vacia y, cuando el cambio es de una pregunta, respondio alguna de
     * sus versiones. Un cambio de ponderacion ({@code itemId == null}) toca todas las no vacias.
     *
     * @param answeredVersions las versiones de pregunta que la entrega respondio
     * @param itemId           la pregunta editada, o {@code null} en un cambio de ponderacion
     * @param itemVersionIds   todas las versiones de la pregunta, de cualquier edad
     * @return si el recalculo la incluye
     */
    public static boolean touches(final Set<Long> answeredVersions, final Long itemId,
                                  final Set<Long> itemVersionIds) {
        if (answeredVersions.isEmpty()) {
            return false;
        }
        return itemId == null || answeredVersions.stream().anyMatch(itemVersionIds::contains);
    }
}
