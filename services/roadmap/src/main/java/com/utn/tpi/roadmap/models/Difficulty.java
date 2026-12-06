package com.utn.tpi.roadmap.models;

/**
 * Dificultad de un desafío (HU-41, T-41.2): solo se guarda, el XP lo
 * calcula el Motor (PAR-01). Null = sin dificultad informada.
 */
public enum Difficulty {

    /** Básica. */
    BASIC,

    /** Media. */
    MEDIUM,

    /** Avanzada. */
    ADVANCED
}
