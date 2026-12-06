package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.corrections.SettledAnswerResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.SettledVersionResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.CorrectionHistoryEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionHistoryRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * CI-75 / HU56: Servicio para la consulta y registro de respuestas con nota asentada.
 * Proporciona el listado anonimo de respuestas propias y el alta de identificadores
 * de correccion para preguntas cortas al cerrar la evaluacion.
 */
@Service
@RequiredArgsConstructor
public class SettledAnswersService {

    /** Repositorio de la cola de correccion manual. */
    private final ManualCorrectionRepository corrections;

    /** Repositorio del historial inmutable de correcciones. */
    private final CorrectionHistoryRepository historyRepository;

    /** Mapeador JSON para leer consignas y respuestas. */
    private final JsonMapper mapper;

    /** Lectura del curso o fallback del autor. */
    private final ContentAccessGuard access;

    /**
     * CI-75 / HU56: lista las respuestas con nota de un contenido propio, sin datos de identidad o tiempos.
     * La consigna es la vista y la rubrica sigue el criterio vigente de CI-68, igual que la cola pendiente.
     *
     * @param organizationId HU112: the caller's organization
     * @param teacherId profesor del gateway
     * @param contentId contenido solicitado
     * @return respuestas anonimas ordenadas por correction_id; vacio para un contenido ajeno o inexistente
     */
    @Transactional(readOnly = true)
    public List<SettledAnswerResponse> settled(final UUID organizationId, final String teacherId,
                                               final UUID contentId) {
        return settled(organizationId, teacherId, contentId, null);
    }

    /**
     * Respuestas de una version dentro del curso solicitado.
     * @param organizationId HU112: organization that owns the content
     * @param teacherId lector
     * @param contentId version
     * @param cohortId curso opcional
     * @return respuestas anonimas
     */
    @Transactional(readOnly = true)
    public List<SettledAnswerResponse> settled(final UUID organizationId, final String teacherId,
                                               final UUID contentId, final UUID cohortId) {
        access.requireCourseReader(organizationId, cohortId, teacherId);
        final var content = readableContent(organizationId, teacherId, contentId, cohortId);
        final List<ItemType> types = List.of(ItemType.OPEN_ANSWER, ItemType.SHORT_ANSWER);
        final List<ManualCorrectionRepository.SettledRow> rows = content.getCourseCohortId() == null
                ? corrections.findSettledOf(organizationId, content.getAuthorId(), contentId, types)
                : corrections.findSettledOfInCourse(organizationId, content.getCourseCohortId(), contentId, types);
        if (rows.isEmpty()) {
            return List.of();
        }
        final Map<UUID, String> actors = historyRepository.findLatestOf(
                        rows.stream().map(row -> row.correction().getId()).toList()).stream()
                .collect(Collectors.toMap(CorrectionHistoryEntity::getManualCorrectionId, CorrectionHistoryEntity::getTeacherId));
        return rows.stream()
                .map(row -> {
                    final ItemVersionEntity version = row.version();
                    final ManualCorrectionEntity correction = row.correction();
                    final String actor = actors.getOrDefault(correction.getId(), correction.getCorrectedBy());
                    final boolean shortAnswer = ItemType.SHORT_ANSWER.equals(version.getType());
                    final String gradedBy = shortAnswer ? (row.teacherScoreFixed() ? "TEACHER" : "AUTO")
                            : (ManualCorrectionService.SYSTEM_ACTOR.equals(actor) ? "AI" : "TEACHER");
                    return new SettledAnswerResponse(correction.getId(), row.contentId(), row.questionId(), row.questionNumber(),
                            version.getType(),
                            version.getStatement(),
                            OpenAnswerTexts.instructionsOrStatement(OpenAnswerTexts.read(mapper, version.getPayload()),
                                    version.getStatement()),
                            OpenAnswerTexts.text(OpenAnswerTexts.read(mapper, version.gradingVersion().getCriterion()).path("rubric")),
                            row.points(), row.gradeScale(),
                            OpenAnswerTexts.answerText(OpenAnswerTexts.responsesByVersion(mapper, row.answersSnapshot())
                                    .get(version.getId())),
                            row.currentScore(),
                            gradedBy, shortAnswer ? null : CorrectionSuggestionView.of(mapper, correction, row.points()));
                }).toList();
    }

    /**
     * Las versiones del cuestionario de un desafio con intentos en el curso. Lee cualquier docente que
     * pueda leer el curso, no solo el autor.
     * @param organizationId HU112: organizacion de quien consulta
     * @param userId lector
     * @param challengeId desafio del motor
     * @param cohortId curso
     * @return versiones con intentos, de la mas nueva a la mas vieja
     */
    @Transactional(readOnly = true)
    public List<SettledVersionResponse> versions(final UUID organizationId, final String userId,
                                                 final UUID challengeId, final UUID cohortId) {
        access.requireCourseReader(organizationId, cohortId, userId);
        return corrections.findAttemptedVersionsInCourse(organizationId, challengeId, cohortId).stream()
                .map(row -> new SettledVersionResponse(row.contentId(), row.versionNumber(), row.attempts()))
                .toList();
    }

    private ContentEntity readableContent(final UUID organizationId, final String teacherId, final UUID contentId,
                                          final UUID cohortId) {
        final ContentEntity content = access.content(contentId);
        if (!organizationId.equals(content.getOrganizationId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe el contenido");
        }
        access.requireReader(content, teacherId);
        if (cohortId != null && !cohortId.equals(content.getCourseCohortId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe el contenido del curso");
        }
        return content;
    }

    /**
     * Decision del usuario 2026-10-25 / CI-75: asigna UUID aleatorios persistidos a las cortas ya corregidas.
     * Corre al cerrar, sin pedir sugerencias ni agregar pendientes de correccion.
     *
     * @param evaluation evaluacion con el detalle automatico ya persistido
     */
    public void registerSettledShortAnswers(final EvaluationEntity evaluation) {
        final List<ManualCorrectionEntity> entries = corrections.findUnregisteredSettledItems(evaluation.getId(),
                        ItemType.SHORT_ANSWER).stream()
                .map(id -> new ManualCorrectionEntity(UUID.randomUUID(), id, evaluation.getClosedAt())).toList();
        if (!entries.isEmpty()) {
            corrections.saveAll(entries);
        }
    }
}
