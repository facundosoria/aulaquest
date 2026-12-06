package com.utn.socialnotifications.chat.retention.model;

/**
 * Lifecycle status of an academic channel under retention (HU 5/2 - T01, RF-CHT-08).
 */
@SuppressWarnings("PMD.CommentSize")
public enum RetentionStatus {

    /** The channel is actively preserved within its retention period. */
    VIGENTE,

    /** The retention period has expired; awaiting ADMIN decision (extend or anonymize). */
    PENDIENTE_DE_DECISION,

    /** The ADMIN has decided to extend the retention period. */
    EXTENDIDO,

    /** Anonymization is currently in progress for the batch or channel (HU 5/5 - T03). */
    ANONIMIZACION_EN_CURSO,

    /** The channel has been marked for anonymization (terminal state). */
    ANONIMIZADO
}
