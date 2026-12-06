package ar.edu.utn.frc.tup.p4.community.moderation.domain;

/**
 * Motivo de un reporte de contenido.
 */
public enum ReportReason {

    /** Contenido repetitivo o sin valor para la comunidad. */
    SPAM,

    /** Lenguaje ofensivo o agresivo. */
    OFFENSIVE,

    /** Contenido duplicado de otro ya existente. */
    DUPLICATE,

    /** Contenido inapropiado para el contexto academico. */
    INAPPROPRIATE,

    /** Otro motivo; exige una descripcion textual. */
    OTHER
}
