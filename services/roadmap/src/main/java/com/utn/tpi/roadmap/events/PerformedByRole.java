package com.utn.tpi.roadmap.events;

/**
 * Quién provocó el cierre del intento, según el evento de cierre del Motor
 * de Desafíos (Grupo 9): {@code docs/contracts/motor-desafios-evento-cierre.md}.
 */
public enum PerformedByRole {

    /** El alumno (cierre normal o abandono). */
    STUDENT,

    /** Un profesor anuló el intento. */
    PROFESSOR,

    /** Un admin anuló el intento. */
    ADMIN,

    /** El sistema cerró el intento por vencimiento del plazo de corrección. */
    SYSTEM
}
