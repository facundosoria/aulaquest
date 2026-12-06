package com.utn.tpi.roadmap.models;

/**
 * Criterio de orden del ranking de un roadmap (HU-45, T-45.11, CA5): por XP o
 * por NOTAS (promedio de la mejor nota de cada desafío rendido). Lo elige el
 * profesor en cada roadmap.
 */
public enum RankingOrder {

    /** Ordena por XP total acumulado (por defecto). */
    XP,

    /** Ordena por promedio de las mejores notas de cada desafío rendido. */
    SCORE
}
