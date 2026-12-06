package com.utn.socialnotifications.notifications.templates.logging;

/**
 * Category of discrepancy between an event payload and its template contract (G02-T11).
 */
@SuppressWarnings("PMD.CommentSize")
public enum TemplateDiscrepancyType {

    /** Missing or null variable in payload replaced by template fallback value. */
    FALLBACK_APLICADO,

    /** Variable present in payload but with invalid type per template specification (G02-T06). */
    TIPO_INVALIDO,

    /** Surplus field present in payload that was not declared in template specification. */
    CAMPO_SOBRANTE
}
