package com.utn.tpi.roadmap.models;

/**
 * Origen del job de recuperación.
 */
public enum RecoveryJobTrigger {

    /** Lo creó el backend al quedar iniciable un desafío de la sección. */
    AUTO,

    /** Lo pidió un docente desde "Nuevo desafío" en el drawer. */
    MANUAL
}
