package com.utn.tpi.roadmap.clients.motor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Lectura del catálogo de desafíos del Motor (HU-01, T-01.1).
 * Interfaz única del contrato: cambiar el doble por el cliente real
 * no toca a los consumidores.
 */
public interface MotorCatalogClient {

    /**
     * Indica si el Motor conoce el desafío.
     * Ausente = el Motor no lo conoce; que no responda es otra cosa
     * y se señala con la excepción.
     * @param challengeId identificador del desafío
     * @return true si existe en el catálogo
     * @throws MotorCatalogUnavailableException si el Motor no responde
     */
    boolean existsChallenge(UUID challengeId);

    /**
     * Detalle de un desafío publicado o no (HU-47, T2). Vacío = el Motor
     * respondió que no existe; que no responda se señala con la excepción.
     * @param challengeId identificador del desafío
     * @return el detalle, o vacío si el Motor no lo conoce
     * @throws MotorCatalogUnavailableException si el Motor no responde
     */
    Optional<MotorChallengeDetail> findChallenge(UUID challengeId);

    /**
     * Pool de desafíos publicados, para asignar desafíos al roadmap y
     * validar autoría (HU-47).
     * Vacío = el Motor respondió y no tiene publicados; que no responda
     * (o que rechace el token) se señala con la excepción.
     * @return desafíos publicados, en el orden del Motor
     * @throws MotorCatalogUnavailableException si el Motor no responde
     */
    List<MotorChallenge> fetchPublishedChallenges();

    /**
     * Desafíos publicados de una cohorte. El cliente HTTP pide al Motor
     * solo esa cohorte ({@code course_cohort_id}); este default filtra
     * el pool completo.
     * @param courseCohortId cohorte pedida
     * @return desafíos publicados de esa cohorte
     * @throws MotorCatalogUnavailableException si el Motor no responde
     */
    default List<MotorChallenge> fetchPublishedChallenges(UUID courseCohortId) {
        return fetchPublishedChallenges().stream()
                .filter(challenge -> courseCohortId.equals(challenge.courseCohortId()))
                .toList();
    }

    /**
     * Desafíos en borrador. Con el token de servicio el Motor solo lista PUBLISHED,
     * así que el cliente HTTP no llama y este default queda vacío. El autor de un
     * borrador sale del detalle ({@code GET /challenges/{id}}).
     * @return desafíos en borrador; vacío con el Motor real
     */
    default List<MotorChallenge> fetchDraftChallenges() {
        return List.of();
    }

    /**
     * Consulta por lote los desafíos en el catálogo del Motor (refs #421, #453).
     * Devuelve solo los publicados, con su título; omite desconocidos, borradores
     * y archivados.
     * @param challengeIds identificadores de los desafíos a consultar
     * @return desafíos publicados encontrados, con su título
     * @throws MotorCatalogUnavailableException si el Motor no responde
     */
    List<MotorChallenge> lookupChallenges(List<UUID> challengeIds);
}
