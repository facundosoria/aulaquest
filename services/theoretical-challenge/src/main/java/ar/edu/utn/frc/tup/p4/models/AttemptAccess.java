package ar.edu.utn.frc.tup.p4.models;

import java.time.Instant;
import java.util.UUID;

/**
 * El intento de un alumno ya resuelto contra {@code draft_attempt} (HU65): de quien es, sobre que
 * contenido, hasta cuando acepta guardados y que pasa al vencer.
 *
 * <p>Reemplaza al "vale firmado" del G09 que proponia HU15: desde HU65 el motor abre el intento
 * con {@code POST /attempts}, y la autorizacion es esa fila comparada con el {@code X-User-Id}
 * del gateway. No hay firma que verificar.</p>
 *
 * @param studentId   el alumno dueno del intento
 * @param contentId   el contenido que se rinde
 * @param attemptId   el intento del motor
 * @param closesAt    el plazo que mando el motor, o {@code null} si no mando ninguno
 * @param onTimeLimit HU102: que hace el motor al vencer, o {@code null} si no lo mando
 */
public record AttemptAccess(String studentId, UUID contentId, UUID attemptId, Instant closesAt,
                            OnTimeLimit onTimeLimit) {

    /**
     * Un intento sin {@code on_time_limit}, como los abria el motor antes de HU102.
     *
     * @param student  el alumno dueno del intento
     * @param content  el contenido que se rinde
     * @param attempt  el intento del motor
     * @param deadline el plazo que mando el motor, o {@code null}
     */
    public AttemptAccess(final String student, final UUID content, final UUID attempt, final Instant deadline) {
        this(student, content, attempt, deadline, null);
    }

    /**
     * Si en ese instante todavia no llego el plazo (H-23: sin tolerancia).
     *
     * @param now el instante de la operacion, tomado despues de esperar el bloqueo
     * @return {@code true} si no hay plazo o si todavia no llego
     */
    public boolean isOpenAt(final Instant now) {
        return closesAt == null || now.isBefore(closesAt);
    }

    /**
     * HU102: si el alumno puede entregar en ese instante. Despues del plazo solo puede con
     * {@link OnTimeLimit#MARK_LATE} (el opt-in del profesor) o si el motor no mando la accion, como
     * antes de HU102. Con {@link OnTimeLimit#SUBMIT} entrega el motor y con {@link OnTimeLimit#CLOSE}
     * el intento se cierra sin entrega.
     *
     * @param now el instante de la entrega
     * @return {@code true} si la entrega se admite
     */
    public boolean acceptsSubmissionAt(final Instant now) {
        return isOpenAt(now) || onTimeLimit == null || onTimeLimit == OnTimeLimit.MARK_LATE;
    }
}
