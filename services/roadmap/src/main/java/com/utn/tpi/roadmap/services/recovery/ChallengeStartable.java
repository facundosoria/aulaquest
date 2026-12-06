package com.utn.tpi.roadmap.services.recovery;

import com.utn.tpi.roadmap.models.RecoveryModality;

import java.util.UUID;

/**
 * Un desafío de la sección quedó iniciable y puede necesitar recuperación.
 *
 * @param courseCohortId cohorte
 * @param roadmapId roadmap
 * @param sectionId sección
 * @param nodeId nodo que quedó iniciable
 * @param challengeId desafío del nodo
 * @param modality modalidad del desafío
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeStartable(UUID courseCohortId, UUID roadmapId, UUID sectionId, UUID nodeId,
                                 UUID challengeId, RecoveryModality modality) {
}
