package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.AttemptAccess;

import java.time.Instant;

/**
 * HU102 - El plazo {@code closes_at} que manda el motor, aplicado a las operaciones del alumno.
 *
 * <p>Es el unico lugar que rechaza por plazo; las reglas viven en {@link AttemptAccess}. Despues del
 * plazo no se escribe el borrador nunca, y la entrega depende de {@code on_time_limit}. La lectura
 * ({@code student-view}) no pasa por aca: el alumno sigue viendo lo que guardo, en solo lectura, y
 * con MARK_LATE entra desde ahi a entregar tarde.</p>
 */
public final class AttemptDeadline {

    /** El mensaje del 409 cuando el plazo ya paso. Igual en todas las operaciones del alumno. */
    public static final String PASSED = "el plazo del intento ya paso";

    /** HU102: el mensaje del 409 cuando el motor ya cerro el intento sin entrega (CLOSE). */
    public static final String CLOSED_BY_ENGINE = "el motor cerro el intento sin entrega";

    private AttemptDeadline() {
    }

    /**
     * Rechaza una escritura del borrador si el plazo ya llego.
     *
     * @param attempt el intento ya resuelto contra el alumno
     * @param now     el instante de la operacion, tomado despues del bloqueo
     * @throws TheoryException 409 {@code THEORY_ATTEMPT_DEADLINE_PASSED}
     */
    public static void requireWritable(final AttemptAccess attempt, final Instant now) {
        if (!attempt.isOpenAt(now)) {
            throw deadlinePassed();
        }
    }

    /**
     * Rechaza una entrega del alumno que el plazo ya no admite (ver {@link AttemptAccess#acceptsSubmissionAt}).
     *
     * @param attempt el intento ya resuelto contra el alumno
     * @param now     el instante de la entrega
     * @throws TheoryException 409 {@code THEORY_ATTEMPT_DEADLINE_PASSED}
     */
    public static void requireSubmittable(final AttemptAccess attempt, final Instant now) {
        if (!attempt.acceptsSubmissionAt(now)) {
            throw deadlinePassed();
        }
    }

    private static TheoryException deadlinePassed() {
        return new TheoryException(TheoryErrorCode.THEORY_ATTEMPT_DEADLINE_PASSED, PASSED);
    }
}
