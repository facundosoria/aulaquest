package ar.edu.utn.frc.tup.p4.models;

/**
 * Estado del resultado de cada respuesta en la rectificacion masiva.
 */
public enum BulkItemStatus {
    /** El puntaje de la respuesta fue actualizado. */
    UPDATED,
    /** El puntaje ya coincidia con el solicitado y no se modifico. */
    UNCHANGED,
    /** La rectificacion de la respuesta fallo. */
    FAILED
}
