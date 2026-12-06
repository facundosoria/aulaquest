package com.utn.tpi.roadmap.models;

/**
 * Tipos de nodo del roadmap (SCOPE: unidades, desafíos, exámenes, contenidos).
 */
public enum NodeType {

    /** Agrupador dentro de una sección. */
    UNIT,

    /** Material de lectura. */
    CONTENT,

    /** Desafío teórico del motor de desafíos. */
    THEORETICAL_CHALLENGE,

    /** Desafío práctico del motor de desafíos. */
    PRACTICAL_CHALLENGE,

    /** Examen (el modo examen es Fase 3). */
    EXAM,

    /** Inicio de la unidad («Bienvenidos»): lo crea el sistema (HU-64, DEC-018). */
    START,

    /** Fin de la unidad («Felicitaciones»): lo crea el sistema (HU-64, DEC-018). */
    END;

    /**
     * Indica si el nodo se puede iniciar en el motor de desafíos.
     * @return true para desafíos teóricos y prácticos
     */
    public boolean isChallenge() {
        return this == THEORETICAL_CHALLENGE || this == PRACTICAL_CHALLENGE;
    }

    /**
     * Indica si el nodo lleva ícono del catálogo de desafíos (HU-43).
     * @return true para desafíos y exámenes
     */
    public boolean acceptsIcon() {
        return isChallenge() || this == EXAM;
    }

    /**
     * Indica si el nodo es el inicio o el fin de una unidad (HU-64, T-64.1).
     * @return true para START y END
     */
    public boolean isBoundary() {
        return this == START || this == END;
    }

    /**
     * Indica si el nodo admite configuración de desafío (dificultad, límites, ítems).
     * @return true para desafíos y exámenes
     */
    public boolean supportsChallengeConfig() {
        return isChallenge() || this == EXAM;
    }
}
