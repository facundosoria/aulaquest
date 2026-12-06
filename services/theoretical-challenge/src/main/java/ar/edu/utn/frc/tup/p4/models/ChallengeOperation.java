package ar.edu.utn.frc.tup.p4.models;

/** Operaciones del historial del cuestionario, independientes de las notas de alumnos. */
public enum ChallengeOperation {
    /** Primera composicion. */
    CREATE,
    /** Cambio de preguntas o de su orden. */
    EDIT_QUESTIONS,
    /** Edicion del texto o criterio de una copia. */
    EDIT_QUESTION_TEXT,
    /** Ponderacion en la misma version, con recalculo. */
    EDIT_POINTS,
    /** Cambio de configuracion. */
    EDIT_CONFIG,
    /** Nueva version a partir de una anterior. */
    RESTORE,
    /** Baja definitiva informada por el Motor. */
    DEACTIVATE
}
