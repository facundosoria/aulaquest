package com.utn.tpi.roadmap.services.recovery;

import com.utn.tpi.roadmap.entities.NodeEntity;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.RecoveryModality;

/**
 * Condición única del disparador: un desafío común que ya se puede iniciar.
 */
public final class RecoveryStartability {

    private RecoveryStartability() {
    }

    /**
     * Indica si el nodo puede disparar una recuperación.
     * @param node nodo recién creado o editado
     * @return true si es un desafío teórico/práctico iniciable que gasta vidas
     */
    public static boolean isStartable(NodeEntity node) {
        return node != null && node.getChallengeId() != null && node.getSection() != null
                && node.isAvailable() && node.isChallengePublished() && !node.isChallengeUnavailable()
                && node.getLivesPolicy() == LivesPolicy.STANDARD
                && RecoveryModality.of(node.getType()) != null;
    }
}
