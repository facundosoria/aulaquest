package com.utn.tpi.roadmap.models;

/**
 * Estados del job de recuperación. La generación con IA corre en el front con
 * identidad docente; el backend guarda el estado para que cualquier docente
 * retome la revisión, incluso desde otra sesión.
 */
public enum RecoveryJobStatus {

    /** Esperando que el front empiece a generar. */
    QUEUED,

    /** El front está generando el desafío con IA. */
    GENERATING,

    /** Hay una propuesta completa esperando revisión. */
    READY_FOR_REVIEW,

    /** El docente guardó la propuesta como borrador y se genera otra. */
    DRAFT_SAVED,

    /** El docente decidió retomarlo más tarde. */
    DEFERRED,

    /** Publicando el desafío y creando o ampliando el pool. */
    PUBLISHING,

    /** Recuperación creada o sumada al pool. */
    DONE,

    /** Falló la generación o la publicación; se puede reintentar. */
    FAILED,

    /** Se agotaron los reintentos; requiere acción manual. */
    EXHAUSTED,

    /** El docente canceló la recuperación. */
    CANCELLED;

    /**
     * El job todavía ocupa el lugar activo de la sección.
     * @return true salvo en los estados terminales
     */
    public boolean isActive() {
        return this != DONE && this != CANCELLED;
    }

    /**
     * La recuperación ya no necesita trabajo.
     * @return true para estados terminales
     */
    public boolean isTerminal() {
        return this == DONE || this == CANCELLED;
    }
}
