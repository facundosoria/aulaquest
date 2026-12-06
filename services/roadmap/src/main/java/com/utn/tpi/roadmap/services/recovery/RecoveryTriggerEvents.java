package com.utn.tpi.roadmap.services.recovery;

import com.utn.tpi.roadmap.models.RecoveryModality;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Publica el pedido de recuperación después del commit de la edición que dejó
 * el desafío iniciable. Un fallo al crear el job nunca revierte el nodo.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class RecoveryTriggerEvents {

    /** Publicador de eventos de aplicación. */
    private final ApplicationEventPublisher publisher;

    /**
     * Pide evaluar la recuperación de una sección.
     * @param courseCohortId cohorte
     * @param roadmapId roadmap
     * @param sectionId sección
     * @param nodeId nodo
     * @param challengeId desafío
     * @param modality modalidad
     */
    public void request(UUID courseCohortId, UUID roadmapId, UUID sectionId, UUID nodeId,
                        UUID challengeId, RecoveryModality modality) {
        publisher.publishEvent(new ChallengeStartable(courseCohortId, roadmapId, sectionId, nodeId,
                challengeId, modality));
    }
}
