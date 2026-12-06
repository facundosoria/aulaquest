package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogUnavailableException;
import com.utn.tpi.roadmap.clients.motor.MotorChallenge;
import com.utn.tpi.roadmap.dtos.CohortChallengesDtos.CohortChallengeItem;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Desafíos publicados asignados en una cohorte, con su título. Los títulos
 * salen de la consulta por lote al catálogo del Motor (refs #421, #453),
 * que devuelve solo los publicados y sin tope de cantidad.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CohortChallengesService {

    /** Nodos de la cohorte. */
    private final NodeRepository nodes;

    /** Catálogo de desafíos del Motor. */
    private final MotorCatalogClient motor;

    /** Orden por título sin distinguir mayúsculas, nulos al final, y por id si empatan. */
    private static final Comparator<CohortChallengeItem> BY_TITLE_THEN_ID = Comparator
            .comparing(CohortChallengeItem::title, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
            .thenComparing(CohortChallengeItem::challengeId);

    /**
     * Desafíos publicados de la cohorte, con título. Con el Motor caído el
     * staff recibe los ids con título nulo y el alumno, el 503.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param degradeWhenMotorDown true para staff; false para el alumno
     * @return los desafíos, ordenados por título (nulos al final) y por id
     */
    public List<CohortChallengeItem> list(UUID courseCohortId, boolean degradeWhenMotorDown) {
        List<UUID> ids = nodes.findDistinctChallengeIdsByCohort(courseCohortId);
        if (ids.isEmpty()) {
            return List.of();
        }
        try {
            // HashMap y no toMap: el Motor puede mandar un título nulo.
            Map<UUID, String> titles = new HashMap<>();
            for (MotorChallenge challenge : motor.lookupChallenges(ids)) {
                titles.putIfAbsent(challenge.id(), challenge.title());
            }
            return ids.stream().filter(titles::containsKey)
                    .map(id -> new CohortChallengeItem(id, titles.get(id)))
                    .sorted(BY_TITLE_THEN_ID).toList();
        } catch (MotorCatalogUnavailableException e) {
            if (!degradeWhenMotorDown) {
                throw e;
            }
            log.warn("Motor no responde; la cohorte {} devuelve sus desafíos sin título: {}",
                    courseCohortId, e.getMessage());
            return ids.stream().map(id -> new CohortChallengeItem(id, null)).sorted(BY_TITLE_THEN_ID).toList();
        }
    }
}
