package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.entities.RoadmapEntity;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.models.Roadmap;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Optional;

/**
 * Ubica el roadmap donde se registra un resultado del Motor (T-19.4, DEC-017).
 * El {@code nodeId} del evento es una pista condicionada (D-EVCIERRE-02).
 */
@Component
@RequiredArgsConstructor
public class ResultRoadmapLocator {

    /** Clave de {@code messages.properties} para un nodo que no existe. */
    private static final String NODE_NOT_FOUND = "node.not-found";

    /** Nodos, para seguir la pista del evento. */
    private final NodeRepository nodes;

    /** Roadmaps, para el principal del curso. */
    private final RoadmapRepository roadmaps;

    /** Mensajes i18n. */
    private final MessageSource messages;

    /**
     * Roadmap del nodo si el nodo existe, es del curso del evento y su
     * desafío coincide; si no, el principal del curso, donde
     * {@link ChallengeNodeResolver} cae a {@code challengeId}.
     * @param result resultado del motor
     * @return el roadmap donde se registra el resultado
     * @throws NonRetryableEventException si el curso no tiene principal
     */
    public Roadmap locate(ChallengeResult result) {
        if (result.nodeIdHint() != null) {
            Optional<RoadmapEntity> hinted = nodes.findById(result.nodeIdHint())
                    .filter(n -> result.challengeId().equals(n.getChallengeId()))
                    .map(n -> n.getSection().getRoadmap())
                    .filter(r -> result.courseCohortId().equals(r.getCourseCohortId()));
            if (hinted.isPresent()) {
                return hinted.get().toModel();
            }
        }
        return roadmaps.findByCourseCohortIdAndPrimaryTrue(result.courseCohortId()).map(RoadmapEntity::toModel)
                .orElseThrow(() -> new NonRetryableEventException(messages.getMessage(
                        "error." + NODE_NOT_FOUND, new Object[] {result.challengeId()}, Locale.getDefault())));
    }
}
