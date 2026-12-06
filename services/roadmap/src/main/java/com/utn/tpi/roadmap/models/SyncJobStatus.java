package com.utn.tpi.roadmap.models;

/**
 * Estado de un trabajo de sincronización de unidades con Courses (T-37.2).
 * {@code QUEUED} espera su turno, {@code RUNNING} lo está ejecutando un
 * worker con un lease, y {@code DONE}/{@code FAILED} son terminales.
 */
public enum SyncJobStatus {

    /** Esperando que un worker lo reclame. */
    QUEUED,

    /** Reclamado por un worker, con lease vigente. */
    RUNNING,

    /** Terminó bien; el resumen queda en el job. */
    DONE,

    /** Terminó mal y no se reintenta (error de negocio o intentos agotados). */
    FAILED
}
