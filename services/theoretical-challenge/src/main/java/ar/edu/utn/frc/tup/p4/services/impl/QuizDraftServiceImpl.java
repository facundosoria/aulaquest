package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.QuizDraftLimits;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuizDraftResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuizDraftSummary;
import ar.edu.utn.frc.tup.p4.entities.QuizDraftEntity;
import ar.edu.utn.frc.tup.p4.repositories.QuizDraftRepository;
import ar.edu.utn.frc.tup.p4.security.AgentContext;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.services.QuizDraftService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Los borradores del creador de desafios teoricos: guardado, lectura y baja logica del borrador de cada profesor y
 * curso.
 *
 * <p>Todo va por la organizacion y el profesor del contexto: no hay id en la API, asi que no hay forma de tocar el
 * borrador de otro, y el curso es parte de la clave, asi que los borradores de cursos distintos no se mezclan.
 * Las carreras las corta la base: dos primeros guardados a la vez chocan en el indice unico del borrador vivo
 * (409), y un guardado y una baja que se cruzan chocan por {@code @Version} (409). Se hace flush aca para que el
 * 409 salga del pedido y no del commit.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional
public class QuizDraftServiceImpl implements QuizDraftService {

    /** Las filas de borradores. */
    private final QuizDraftRepository drafts;

    /** Serializacion del contenido, igual que las respuestas del borrador de intentos. */
    private final JsonMapper mapper;

    /** Cuanto puede ocupar el borrador entero. */
    private final QuizDraftLimits limits;

    /** El reloj UTC de la aplicacion. */
    private final Clock clock;

    /** La pertenencia al curso, que solo se exige a los pedidos de un agente. */
    private final CourseBankGuard courseGuard;

    /**
     * El borrador vivo del profesor para un curso, con su contenido.
     *
     * @param organizationId la organizacion del contexto validado
     * @param professorId    el profesor
     * @param courseCohortId el curso del desafio
     * @return el borrador
     */
    @Override
    @Transactional(readOnly = true)
    public QuizDraftResponse get(final UUID organizationId, final String professorId, final UUID courseCohortId) {
        guardAgent(organizationId, professorId, courseCohortId);
        final QuizDraftEntity draft = find(organizationId, professorId, courseCohortId)
                .orElseThrow(QuizDraftServiceImpl::notFound);
        return new QuizDraftResponse(draft.getCourseCohortId(), draft.getCreatedAt(), draft.getUpdatedAt(),
                mapper.readTree(draft.getContent()));
    }

    /**
     * Reemplaza el borrador del profesor para ese curso, o lo crea si no tiene uno.
     *
     * @param organizationId la organizacion del contexto validado
     * @param professorId    el profesor
     * @param courseCohortId el curso del desafio
     * @param content        el cuestionario como JSON libre
     * @return lo guardado, sin el contenido
     */
    @Override
    public QuizDraftSummary save(final UUID organizationId, final String professorId, final UUID courseCohortId,
                                 final JsonNode content) {
        guardAgent(organizationId, professorId, courseCohortId);
        final String json = serialize(content);
        final Instant now = clock.instant();
        final QuizDraftEntity draft = find(organizationId, professorId, courseCohortId).map(existing -> {
            existing.replaceContent(json, now);
            return existing;
        }).orElseGet(() -> new QuizDraftEntity(organizationId, professorId, courseCohortId, json, now));
        final QuizDraftEntity saved = drafts.saveAndFlush(draft);
        return new QuizDraftSummary(saved.getCourseCohortId(), saved.getCreatedAt(), saved.getUpdatedAt());
    }

    /**
     * Da de baja el borrador del profesor para un curso.
     *
     * @param organizationId la organizacion del contexto validado
     * @param professorId    el profesor
     * @param courseCohortId el curso del desafio
     */
    @Override
    public void delete(final UUID organizationId, final String professorId, final UUID courseCohortId) {
        guardAgent(organizationId, professorId, courseCohortId);
        final QuizDraftEntity draft = find(organizationId, professorId, courseCohortId)
                .orElseThrow(QuizDraftServiceImpl::notFound);
        draft.markDeleted(clock.instant());
        drafts.saveAndFlush(draft);
    }

    private Optional<QuizDraftEntity> find(final UUID organizationId, final String professorId,
                                           final UUID courseCohortId) {
        return drafts.findByOrganizationIdAndProfessorIdAndCourseCohortIdAndDeletedAtIsNull(organizationId, professorId,
                courseCohortId);
    }

    /**
     * El contenido como texto JSON, si el borrador no supera su tope.
     *
     * @param content el cuestionario
     * @return el texto que se guarda
     * @throws ResponseStatusException 400 si supera el tope
     */
    private String serialize(final JsonNode content) {
        // @NotNull deja pasar el JSON null explicito (NullNode): se rechaza aca.
        if (content.isNull()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "content: es obligatorio");
        }
        final String json = mapper.writeValueAsString(content);
        if (json.length() > limits.maxChars()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "content: el borrador supera los " + limits.maxChars() + " caracteres");
        }
        return json;
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "el profesor no tiene un borrador para ese curso");
    }

    /**
     * Agent requests only: humans keep the previous behavior, with no membership check here.
     *
     * @param organizationId the caller's organization, from the gateway context
     * @param professorId    the professor the agent acts for
     * @param courseCohortId the course cohort of the draft
     */
    private void guardAgent(final UUID organizationId, final String professorId, final UUID courseCohortId) {
        if (AgentContext.isAgent()) {
            courseGuard.requireReader(organizationId, courseCohortId, professorId);
        }
    }
}
