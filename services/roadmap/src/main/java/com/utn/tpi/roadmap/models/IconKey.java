package com.utn.tpi.roadmap.models;

/**
 * Catálogo cerrado de íconos de un desafío (HU-43, P-15), no imagen libre.
 * El selector del front los renderiza en 3D (T-43.3), no con el pixel art
 * de {@code GENERIC_ICONS} de insignias (P-26) — los dos catálogos comparten
 * la mayoría de las claves, pero no están obligados a ser idénticos.
 */
public enum IconKey {

    /** Estrella. */
    GENERIC_STAR,

    /** Gema. */
    GENERIC_GEM,

    /** Espada. */
    GENERIC_SWORD,

    /** Libro. */
    GENERIC_BOOK,

    /** Rayo. */
    GENERIC_LIGHTNING,

    /** Medalla. */
    GENERIC_MEDAL,

    /** Llave. */
    GENERIC_KEY,

    /** Calavera. */
    GENERIC_SKULL
}
