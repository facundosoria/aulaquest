package com.utn.tpi.roadmap.events.outbox;

/**
 * Estados posibles de un evento en la tabla de outbox (T-01.12.5).
 */
public enum OutboxStatus {

    /** Evento encolado en la misma transacción de negocio, pendiente de publicación. */
    PENDING,

    /**
     * Evento reclamado por una instancia y en curso de publicación
     * (lock con vencimiento).
     */
    PROCESSING,

    /** Publicado exitosamente en el broker con ack confirmado. */
    PUBLISHED,

    /**
     * Agotó los reintentos máximos configurados sin éxito.
     * Queda retenido para redrive manual; su payload se publicó best-effort en la DLT.
     */
    FAILED
}
