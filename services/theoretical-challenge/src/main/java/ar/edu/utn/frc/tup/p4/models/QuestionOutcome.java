package ar.edu.utn.frc.tup.p4.models;

/**
 * HU74 (tarea #8195) - Como le fue al alumno en una pregunta de la revision de su intento.
 *
 * <p>Se deriva del puntaje obtenido sobre el asignado (CI-69), el mismo que ya ve el alumno en
 * {@code result}; no agrega informacion de correccion nueva.</p>
 */
public enum QuestionOutcome {

    /** Obtuvo todo lo que valia la pregunta. */
    CORRECT,

    /** Obtuvo algo, pero no todo (credito parcial). */
    PARTIAL,

    /** No obtuvo nada, o no respondio. */
    INCORRECT,

    /** Contesto mal una pregunta con penalizacion y le resto puntos. */
    PENALIZED,

    /** Todavia no tiene puntaje: espera la correccion de un profesor, o el intento no tiene detalle. */
    PENDING
}
