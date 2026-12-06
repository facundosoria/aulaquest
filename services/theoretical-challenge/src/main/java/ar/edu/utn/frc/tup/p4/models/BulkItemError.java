package ar.edu.utn.frc.tup.p4.models;

/**
 * Codigo de error por item en la rectificacion masiva.
 */
public enum BulkItemError {
    /** La entrega vencio su plazo de correccion. */
    EXPIRED,
    /** La respuesta no existe o no pertenece al contenido y profesor solicitados. */
    NOT_FOUND,
    /** El puntaje solicitado no es valido para la pregunta (negativo, mas de 2 decimales o mayor al maximo). */
    INVALID_POINTS,
    /** El estado actual impide rectificar, sin evidencia de vencimiento. */
    THEORY_CORRECTION_STATE_CONFLICT,
    /** Rechazo de datos que no identifica al puntaje como causa. */
    THEORY_CORRECTION_INVALID_REQUEST,
    /** Falla tecnica del item; no se confirma su transaccion y el lote continua. */
    TECHNICAL_FAILURE,
    /** Existe un conflicto de recalculo asincrono (HU53) pendiente de resolucion. */
    RECALCULATION_PENDING
}
