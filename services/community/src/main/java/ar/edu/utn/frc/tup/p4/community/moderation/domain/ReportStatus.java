package ar.edu.utn.frc.tup.p4.community.moderation.domain;

/**
 * Estado de un reporte de contenido dentro de una cohorte: nace {@code PENDING}
 * y termina {@code RESOLVED} o {@code DISMISSED} cuando un moderador decide.
 */
public enum ReportStatus {

    /** Reporte creado y todavia pendiente de revision. */
    PENDING,

    /** Reporte revisado con una accion de moderacion sobre el contenido. */
    RESOLVED,

    /** Reporte descartado por el moderador sin tocar el contenido. */
    DISMISSED
}
