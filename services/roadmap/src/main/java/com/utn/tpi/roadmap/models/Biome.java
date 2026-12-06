package com.utn.tpi.roadmap.models;

/**
 * Catálogo cerrado de biomas de una sección (RF-CUR-04):
 * cómo dibuja el front su mapa hexagonal. Solo visual,
 * no afecta desbloqueo, XP ni progreso.
 * Null en la sección = pradera, el default del front.
 */
public enum Biome {

    /** Pradera (default del front). */
    MEADOW,

    /** Desierto. */
    DESERT,

    /** Nieve. */
    SNOW,

    /** Lava. */
    LAVA,

    /** Luna / espacio. */
    SPACE,

    /** Apocalipsis zombie. */
    ZOMBIE,

    /** Ciudad cyberpunk. */
    CYBERPUNK,

    /** Cementerio. */
    CEMETERY,

    /** Japón feudal. */
    JAPAN,

    /** Isla pirata. */
    PIRATE_ISLAND
}
