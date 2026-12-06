package com.utn.tpi.roadmap.models;

/**
 * Origen de una fila de {@code xp_movement} (issue #476). Decide qué consultas
 * la leen: el XP de cofre suma al nivel, al ranking y a las insignias de umbral,
 * pero no es avance académico ni actividad de estudio (DEC-033).
 */
public enum XpSourceType {

    /** Cierre o revisión de un intento del Motor. Siempre lleva {@code challenge_id}. */
    CHALLENGE,

    /**
     * Premio de un cofre de Mercado ({@code CHEST_XP_CREDIT}). Lleva el
     * {@code order_id} en {@code reference_id} y ningún dato de desafío, nodo
     * ni intento.
     */
    MARKET_CHEST
}
