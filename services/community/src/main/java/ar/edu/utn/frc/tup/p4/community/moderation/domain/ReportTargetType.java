package ar.edu.utn.frc.tup.p4.community.moderation.domain;

/**
 * Tipo de contenido que puede ser reportado dentro de una cohorte.
 */
public enum ReportTargetType {

    /** Reporte sobre una pregunta (post). */
    POST,

    /** Reporte sobre una respuesta. */
    ANSWER,

    /** Reporte sobre un comentario. */
    COMMENT,

    /** Reporte sobre una nota del agente (D19). */
    AGENT_NOTE
}
