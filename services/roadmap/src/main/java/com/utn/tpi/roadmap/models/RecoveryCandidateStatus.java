package com.utn.tpi.roadmap.models;

/**
 * Estado de un desafío del pool de recuperación de una sección.
 */
public enum RecoveryCandidateStatus {

    /** Generado y guardado como borrador; todavía no entra al pool. */
    DRAFT,

    /** Publicado y disponible para la rotación. */
    PUBLISHED,

    /** Descartado por el docente al regenerar o cambiar de tipo. */
    DISCARDED,

    /** El Motor dio de baja el desafío. */
    ARCHIVED;

    /**
     * Indica si el desafío ya puede elegirse en la rotación.
     * @return true solo si está publicado
     */
    public boolean availableForRotation() {
        return this == PUBLISHED;
    }
}
