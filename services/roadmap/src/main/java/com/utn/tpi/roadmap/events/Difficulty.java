package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.annotation.JsonAlias;

/**
 * Dificultad del desafío según el contrato del Motor de Desafíos.
 * El Motor manda {@code BASIC/MEDIUM/ADVANCED}: se mapean a la escala
 * interna sin ramificar en los consumidores.
 */
public enum Difficulty {

    /** Dificultad fácil (el Motor la manda como {@code BASIC}). */
    @JsonAlias("BASIC")
    EASY,

    /** Dificultad media. */
    MEDIUM,

    /** Dificultad difícil (el Motor la manda como {@code ADVANCED}). */
    @JsonAlias("ADVANCED")
    HARD
}
