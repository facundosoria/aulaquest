package ar.edu.utn.frc.tup.p4.models;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Estado del intento tal como lo ve el alumno en la pantalla de resultado (HU62).
 *
 * <p>Se deriva del intento y de su evaluacion; distingue el plazo vencido pero sin
 * entregar ({@link #DEADLINE_PASSED}) de la correccion manual pendiente
 * ({@link #UNDER_REVIEW}, cerro diferida sin nota), que son dos situaciones distintas
 * para el alumno. El detalle parcial viaja tambien en {@link #UNDER_REVIEW}.</p>
 */
public enum AttemptResultStatus {

    /** El intento sigue abierto: el alumno todavia puede responder. */
    OPEN,

    /**
     * El plazo vencio pero el intento todavia no se entrego ni se cerro.
     *
     * <p>El alumno <strong>todavia puede entregar</strong>: la entrega tardia se acepta
     * y congela lo guardado antes del plazo. El front tiene que ofrecer "Entregar" en
     * este estado; si no, y con el consumidor de {@code ATTEMPT_EXPIRED} (HU66) apagado,
     * el intento nunca se cierra y el motor nunca recibe la nota.</p>
     */
    DEADLINE_PASSED,

    /** Entregado y diferido: hay al menos una pregunta que corrige un profesor, sin nota aun. */
    UNDER_REVIEW,

    /** Corregido: hay nota y detalle por pregunta. */
    GRADED,

    /** Entregado sin respuestas: se congelo sin nada que corregir. */
    NO_ANSWERS,

    /**
     * HU82: el profesor no corrigio a tiempo y el motor cerro el intento sin nota. Tambien cuando
     * la nota se cargo pero el motor ya la habia vencido: el alumno ve lo mismo que registra el
     * motor. No trae nota ni detalle.
     */
    CORRECTION_EXPIRED,

    /**
     * HU102: el plazo vencio con {@code on_time_limit} CLOSE y el motor cerro el intento sin
     * entrega. No hay nota ni detalle, y ya no se puede entregar.
     */
    CLOSED_BY_ENGINE,

    /**
     * HU102: el alumno entrego tarde (MARK_LATE) y el motor rechazo la entrega por su
     * {@code late_policy}. No trae nota ni detalle.
     */
    LATE_REJECTED;

    /**
     * Traduce el estado persistido al contrato del alumno, sin inventar una nota.
     *
     * @param status estado de la evaluacion
     * @param grade nota consolidada, o null mientras falta correccion
     * @return estado visible del intento entregado
     */
    public static AttemptResultStatus fromEvaluation(final String status, final BigDecimal grade) {
        return fromEvaluation(status, grade, null);
    }

    /**
     * Traduce el estado persistido al contrato del alumno, contando el aviso del motor (HU82).
     *
     * @param status          estado de la evaluacion
     * @param grade           nota consolidada, o null mientras falta correccion
     * @param engineExpiredAt cuando el motor aviso que vencio el intento, o null
     * @return estado visible del intento entregado
     */
    public static AttemptResultStatus fromEvaluation(final String status, final BigDecimal grade,
                                                     final Instant engineExpiredAt) {
        return fromEvaluation(status, grade, engineExpiredAt, null);
    }

    /**
     * Traduce el estado persistido al contrato del alumno, contando los avisos del motor (HU82 y
     * HU102). El rechazo de una entrega tardia manda sobre el resto: el motor no la tomo.
     *
     * @param status           estado de la evaluacion
     * @param grade            nota consolidada, o null mientras falta correccion
     * @param engineExpiredAt  cuando el motor aviso que vencio el intento, o null
     * @param engineRejectedAt cuando el motor rechazo la entrega tardia, o null
     * @return estado visible del intento entregado
     */
    public static AttemptResultStatus fromEvaluation(final String status, final BigDecimal grade,
                                                     final Instant engineExpiredAt, final Instant engineRejectedAt) {
        if (engineRejectedAt != null) {
            return LATE_REJECTED;
        }
        if (EvaluationStatus.EXPIRED.equals(status) || engineExpiredAt != null) {
            return CORRECTION_EXPIRED;
        }
        if (EvaluationStatus.NO_ANSWERS.equals(status)) {
            return NO_ANSWERS;
        }
        if (EvaluationStatus.PENDING.equals(status)) {
            return UNDER_REVIEW;
        }
        return grade == null ? UNDER_REVIEW : GRADED;
    }
}
