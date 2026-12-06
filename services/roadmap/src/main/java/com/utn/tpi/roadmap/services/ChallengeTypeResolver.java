package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorChallengeDetail;
import com.utn.tpi.roadmap.dtos.GateDtos.ChallengeType;
import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.NodeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Modalidad del desafío que abre un nodo, para el gate del alumno (#377).
 * Un nodo de desafío la lleva en su tipo; un examen no, así que se lee del
 * catálogo del Motor. La modalidad es informativa: si el Motor no responde o
 * responde algo inesperado, el gate sigue sin ella y nunca bloquea el intento.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChallengeTypeResolver {

    /** Catálogo del Motor, con la modalidad de cada desafío. */
    private final MotorCatalogClient motorCatalog;

    /**
     * Modalidad del desafío que abre el nodo.
     * @param node nodo evaluado por el gate
     * @return la modalidad, o {@code null} si el nodo no es de desafío ni examen, o
     *         si el Motor no informa la del examen
     */
    public ChallengeType typeOf(NodeEntity node) {
        // Un nodo de desafío lleva la modalidad en su tipo, con o sin
        // desafío vinculado; uno de recuperación rota dentro de su tipo.
        ChallengeType byNodeType = ChallengeType.of(node.getType());
        if (byNodeType != null) {
            return byNodeType;
        }
        UUID challengeId = node.getChallengeId();
        if (node.getType() != NodeType.EXAM || challengeId == null) {
            return null;
        }
        try {
            return motorCatalog.findChallenge(challengeId)
                    .map(MotorChallengeDetail::nodeType)
                    .map(ChallengeType::of)
                    .orElse(null);
        } catch (RuntimeException e) {
            // Cualquier falla, no solo un Motor caído: una respuesta mal formada tampoco puede
            // convertir el gate en un 500 por un dato que es solo informativo.
            log.warn("Gate sin la modalidad del examen {} (desafío {}): {}",
                    node.getId(), challengeId, e.getMessage());
            return null;
        }
    }
}
