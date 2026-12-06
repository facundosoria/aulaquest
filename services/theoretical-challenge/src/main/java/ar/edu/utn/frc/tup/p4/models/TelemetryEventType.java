package ar.edu.utn.frc.tup.p4.models;

/** Tipos cerrados de hechos que el cliente registra durante un intento (HU113). */
public enum TelemetryEventType {
    /** El documento dejó de estar visible. */
    VISIBILITY_HIDDEN,
    /** El documento volvió a ser visible. */
    VISIBILITY_VISIBLE,
    /** La ventana perdió el foco. */
    WINDOW_BLUR,
    /** La ventana recuperó el foco. */
    WINDOW_FOCUS,
    /** Se pegó contenido en una respuesta. */
    PASTE,
    /** Se copió contenido desde el enunciado. */
    COPY,
    /** Se registró una diferencia de entrada. */
    INPUT_DELTA,
    /** Se registró una captura del texto de respuesta. */
    ANSWER_SNAPSHOT
}
