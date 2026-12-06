package ar.edu.utn.frc.tup.p4.models;

/**
 * Modo de asignacion de puntaje en la rectificacion masiva docente.
 */
public enum BulkRectifyMode {
    /** Asigna el puntaje maximo vigente de cada pregunta. */
    FULL_SCORE,
    /** Asigna cero puntos a cada pregunta. */
    ZERO,
    /** Asigna un puntaje fijo validado contra el maximo de cada pregunta. */
    POINTS
}
