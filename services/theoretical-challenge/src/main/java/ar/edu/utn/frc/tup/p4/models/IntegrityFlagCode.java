package ar.edu.utn.frc.tup.p4.models;

/** Reglas del catálogo de alertas de integridad (HU113). */
public enum IntegrityFlagCode {
    /** Pegado externo que alcanza el umbral configurado. */
    EXTERNAL_PASTE,
    /** Inserción demasiado grande para las teclas registradas. */
    INSERTION_BURST,
    /** Salida prolongada del examen durante una pregunta. */
    LEFT_EXAM,
    /** Inserción o pegado inmediato después de volver al examen. */
    ANSWER_AFTER_LEAVING,
    /** Copia detectada desde el enunciado. */
    STATEMENT_COPIED,
    /** Velocidad de tipeo superior al umbral configurado. */
    TYPING_TOO_FAST
}
