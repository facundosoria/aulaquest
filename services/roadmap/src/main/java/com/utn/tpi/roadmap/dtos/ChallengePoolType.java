package com.utn.tpi.roadmap.dtos;

import com.utn.tpi.roadmap.models.NodeType;

/**
 * Tipo de desafío que pide el editor al pool ({@code ?type=}, HU-47).
 * El valor de wire coincide con el nombre del enum y con el del Motor;
 * cada constante conoce el tipo de nodo de Roadmap con el que se filtra.
 */
public enum ChallengePoolType {

    /** Desafío práctico del Motor. */
    PRACTICAL(NodeType.PRACTICAL_CHALLENGE),

    /** Desafío teórico del Motor. */
    THEORETICAL(NodeType.THEORETICAL_CHALLENGE);

    /** Tipo de nodo de Roadmap equivalente. */
    private final NodeType resolvedNodeType;

    ChallengePoolType(NodeType nodeType) {
        this.resolvedNodeType = nodeType;
    }

    /**
     * Tipo de nodo con el que se filtra el pool.
     * @return el tipo de nodo equivalente
     */
    public NodeType nodeType() {
        return resolvedNodeType;
    }
}
