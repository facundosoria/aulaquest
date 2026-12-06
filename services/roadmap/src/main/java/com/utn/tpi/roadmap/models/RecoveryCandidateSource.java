package com.utn.tpi.roadmap.models;

/**
 * De dónde salió un desafío del pool de recuperación.
 */
public enum RecoveryCandidateSource {

    /** Ya estaba vinculado a un nodo de la sección. */
    NODE,

    /** Lo generó la IA desde la revisión. */
    GENERATED,

    /** Lo creó o eligió el docente desde "Nuevo desafío". */
    MANUAL
}
