package com.utn.tpi.roadmap.clients.motor;

import com.utn.tpi.roadmap.models.NodeType;

import java.util.UUID;

/**
 * Desafío publicado del Motor, ya traducido al tipo de nodo de Roadmap.
 * Es lo mínimo para ubicarlo en el grafo: el contenido académico queda
 * en el Motor.
 * @param id identificador del desafío en el Motor
 * @param nodeType {@code THEORETICAL_CHALLENGE} o {@code PRACTICAL_CHALLENGE}
 * @param title título visible, o null si el Motor no lo informó
 * @param difficulty dificultad informada por el Motor, o null si no la trajo
 * @param authorId autor del desafío en el Motor, o null si no lo informó
 * @param courseCohortId cohorte dueña del desafío, o null si el Motor no la expone
 */
@SuppressWarnings("PMD.CommentSize")
public record MotorChallenge(UUID id, NodeType nodeType, String title, String difficulty, UUID authorId,
                             UUID courseCohortId) {

    /**
     * Desafío sin cohorte (Motores anteriores a F-05 y consumidores que no la necesitan).
     * @param id identificador del desafío en el Motor
     * @param nodeType {@code THEORETICAL_CHALLENGE} o {@code PRACTICAL_CHALLENGE}
     * @param title título visible, o null si el Motor no lo informó
     * @param difficulty dificultad informada por el Motor, o null si no la trajo
     * @param authorId autor del desafío en el Motor, o null si no lo informó
     */
    public MotorChallenge(UUID challengeId, NodeType challengeType, String challengeTitle,
                          String challengeDifficulty, UUID challengeAuthorId) {
        this(challengeId, challengeType, challengeTitle, challengeDifficulty, challengeAuthorId, null);
    }

    /**
     * Desafío sin dificultad ni autor (consumidores que no los necesitan).
     * @param challengeId identificador del desafío
     * @param challengeType tipo de nodo del desafío
     * @param challengeTitle título visible
     */
    public MotorChallenge(UUID challengeId, NodeType challengeType, String challengeTitle) {
        this(challengeId, challengeType, challengeTitle, null, null, null);
    }

    /** Valida que el desafío se pueda ubicar en un nodo. */
    public MotorChallenge {
        if (id == null) {
            throw new IllegalArgumentException("El desafío necesita id");
        }
        if (nodeType == null || !nodeType.isChallenge()) {
            throw new IllegalArgumentException("El tipo de nodo tiene que ser un desafío: " + nodeType);
        }
    }
}
