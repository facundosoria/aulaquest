package com.utn.tpi.roadmap.models;

/**
 * Modalidad de una recuperación de vida: el desafío que se genera o reutiliza.
 */
@SuppressWarnings("PMD.CommentSize")
public enum RecoveryModality {

    /** Desafío teórico (quiz). */
    THEORETICAL,

    /** Desafío práctico (plantilla y workspace). */
    PRACTICAL;

    /**
     * Modalidad que corresponde a un tipo de nodo de desafío.
     * @param type tipo de nodo
     * @return la modalidad, o {@code null} si el tipo no es un desafío teórico/práctico
     */
    public static RecoveryModality of(NodeType type) {
        if (type == NodeType.THEORETICAL_CHALLENGE) {
            return THEORETICAL;
        }
        return type == NodeType.PRACTICAL_CHALLENGE ? PRACTICAL : null;
    }

    /**
     * Tipo de nodo que representa esta modalidad.
     * @return el tipo de nodo
     */
    public NodeType nodeType() {
        return this == THEORETICAL ? NodeType.THEORETICAL_CHALLENGE : NodeType.PRACTICAL_CHALLENGE;
    }

    /**
     * La otra modalidad, para el botón "Cambiar" de la revisión.
     * @return la modalidad opuesta
     */
    public RecoveryModality other() {
        return this == THEORETICAL ? PRACTICAL : THEORETICAL;
    }
}
