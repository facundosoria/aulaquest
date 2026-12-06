package com.utn.tpi.roadmap.models;

/**
 * Tipos de criterio de una insignia (HU-20, T-20.3 por los 10 aprobados por el
 * PO; MAX_STREAK se suma en la HU-73, T-73.4). Los nombres siguen los del
 * front. Un valor fuera de esta lista no se deserializa y el request responde
 * 400.
 */
public enum BadgeCriterion {

    /** XP total del alumno en la cohorte mayor o igual al valor. */
    MIN_XP,

    /** Sección completada sin perder vidas. */
    SECTION_NO_LIVES_LOST,

    /** Nodo completado sin reintentos. */
    NODE_NO_RETRIES,

    /** Vida recuperada. */
    LIFE_RECOVERED,

    /** Nivel del curso mayor o igual al valor. */
    LEVEL_REACHED,

    /** Entrada a la zona P90 del ranking. */
    ZONE_P90,

    /** Nodo obligatorio puntual completado: lleva el nodo. */
    SPECIFIC_MANDATORY_NODE,

    /** Al menos un nodo opcional completado. */
    OPTIONAL_NODE_COMPLETED,

    /** Sección completa en 24 horas o menos. */
    SECTION_IN_ONE_DAY,

    /** Primero del grupo en completar un nodo. */
    FIRST_ON_NODE,

    /** Racha máxima de días con actividad mayor o igual al valor (HU-73, T-73.4). */
    MAX_STREAK,

    /** Cierre del tutorial del IDE. */
    IDE_TUTORIAL_COMPLETED;

    /**
     * Indica si el criterio necesita un valor numérico al crearse: XP, nivel,
     * racha o el porcentaje superior del ranking (ZONE_P90).
     * @return true para MIN_XP, LEVEL_REACHED, MAX_STREAK y ZONE_P90
     */
    public boolean requiresValue() {
        return this == MIN_XP || this == LEVEL_REACHED || this == MAX_STREAK || this == ZONE_P90;
    }

    /**
     * Indica si es un criterio que solo traen las insignias fijas del sistema:
     * un profesor no puede crear una igual (la repetiría).
     * @return true para los siete criterios sin valor ni nodo propio
     */
    public boolean systemOnly() {
        return this == SECTION_NO_LIVES_LOST || this == NODE_NO_RETRIES || this == LIFE_RECOVERED
                || this == OPTIONAL_NODE_COMPLETED || this == SECTION_IN_ONE_DAY || this == FIRST_ON_NODE
                || this == IDE_TUTORIAL_COMPLETED;
    }

    /**
     * Indica si el criterio apunta a un nodo puntual.
     * @return true para SPECIFIC_MANDATORY_NODE
     */
    public boolean requiresNode() {
        return this == SPECIFIC_MANDATORY_NODE;
    }
}
