package com.utn.tpi.roadmap.models;

/** Etapa de un intento del cofre: el alumno mira, empieza, elige dos cartas y termina. */
@SuppressWarnings("PMD.CommentSize")
public enum ChestAttemptState {

    /** Cartas en vista previa, todavía sin repartir. */
    READY,

    /** Cartas repartidas, sin ninguna elegida. */
    DEALT,

    /** Primera carta elegida. */
    FIRST,

    /** La segunda carta formó pareja. */
    WON,

    /** La segunda carta no formó pareja. */
    LOST;

    /**
     * Indica si el intento ya terminó.
     * @return true si ganó o perdió
     */
    public boolean resolved() {
        return this == WON || this == LOST;
    }
}
