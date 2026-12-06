package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import java.util.Locale;

/**
 * Modo de clave propia del estudiante que el curso habilita para el asistente, congelado al abrir el intento.
 * Cualquier valor ausente o desconocido es {@link #SYSTEM_ONLY}: nunca se habilita una clave por error.
 */
@SuppressWarnings("PMD.CommentSize")
public enum StudentKeyMode {

    /** Solo se usa la clave de la plataforma (comportamiento historico). */
    SYSTEM_ONLY,

    /** Se intenta la clave del estudiante y, si falla, la de la plataforma en el turno siguiente. */
    STUDENT_THEN_SYSTEM,

    /** Se exige la clave del estudiante. */
    STUDENT_ONLY,

    /** The course policy could not be resolved yet. */
    UNRESOLVED;

    /**
     * Interpreta un valor de la API.
     * @param raw valor, posiblemente nulo
     * @return el modo, o {@link #SYSTEM_ONLY} si el valor es nulo o desconocido
     */
    public static StudentKeyMode of(String raw) {
        if (raw == null || raw.isBlank()) {
            return SYSTEM_ONLY;
        }
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return SYSTEM_ONLY;
        }
    }

    /**
     * Indica si el modo se consulta para un intento: solo practica con asistente (ASSISTED o AGENT).
     * @param attemptMode modo del intento
     * @param policy politica de IA efectiva
     * @return true si el intento puede usar la clave del estudiante
     */
    public static boolean applies(AttemptMode attemptMode, AiPolicy policy) {
        return attemptMode == AttemptMode.PRACTICE && (policy == AiPolicy.ASSISTED || policy == AiPolicy.AGENT);
    }

    /**
     * Indica si el asistente de un intento exige la clave del estudiante.
     * @param attempt el intento
     * @return true solo con STUDENT_ONLY congelado en practica con ASSISTED o AGENT
     */
    public static boolean requiresStudentKey(AttemptEntity attempt) {
        return of(attempt.getStudentKeyMode()) == STUDENT_ONLY
                && applies(AttemptMode.of(attempt.getAttemptMode()), AiPolicy.fromAttempt(attempt));
    }
}
