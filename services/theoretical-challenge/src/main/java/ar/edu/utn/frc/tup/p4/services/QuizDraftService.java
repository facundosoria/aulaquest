package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.contents.QuizDraftResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuizDraftSummary;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

/**
 * Borrador del creador de desafios teoricos. Cada profesor tiene a lo sumo uno por curso, y vive hasta que crea el
 * desafio de ese curso.
 */
public interface QuizDraftService {

    /**
     * El borrador vivo del profesor para un curso, con su contenido.
     *
     * @param organizationId la organizacion del contexto validado
     * @param professorId    el profesor
     * @param courseCohortId el curso del desafio
     * @return el borrador
     * @throws org.springframework.web.server.ResponseStatusException 404 si no tiene borrador para ese curso
     */
    QuizDraftResponse get(UUID organizationId, String professorId, UUID courseCohortId);

    /**
     * Crea el borrador del profesor para ese curso si no tiene uno, o reemplaza el que tiene.
     *
     * @param organizationId la organizacion del contexto validado
     * @param professorId    el profesor
     * @param courseCohortId el curso del desafio
     * @param content        el cuestionario como JSON libre
     * @return lo guardado, sin el contenido
     */
    QuizDraftSummary save(UUID organizationId, String professorId, UUID courseCohortId, JsonNode content);

    /**
     * Da de baja el borrador del profesor para un curso, y deja libre el lugar para el proximo.
     *
     * @param organizationId la organizacion del contexto validado
     * @param professorId    el profesor
     * @param courseCohortId el curso del desafio
     * @throws org.springframework.web.server.ResponseStatusException 404 si no tiene borrador para ese curso
     */
    void delete(UUID organizationId, String professorId, UUID courseCohortId);
}
