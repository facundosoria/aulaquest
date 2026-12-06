package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.appeals.AppealDecision;
import ar.edu.utn.frc.tup.p4.dtos.appeals.AppealResponse;
import ar.edu.utn.frc.tup.p4.dtos.appeals.PendingAppealCountResponse;
import ar.edu.utn.frc.tup.p4.dtos.appeals.PendingAppealResponse;
import ar.edu.utn.frc.tup.p4.dtos.appeals.ResolveAppealRequest;
import ar.edu.utn.frc.tup.p4.dtos.appeals.ResolvedAppealResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.GradeAppealEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.AppealLimits;
import ar.edu.utn.frc.tup.p4.models.AppealStatus;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository.AppealTarget;
import ar.edu.utn.frc.tup.p4.repositories.GradeAppealRepository.PendingAppealRow;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * HU122 - La apelacion del alumno a la nota de una pregunta abierta y su resolucion por el docente.
 *
 * <p>Reglas, todas del lado del servidor:</p>
 * <ul>
 *   <li>el alumno es el que trae el gateway y solo apela un intento propio (CI-75);</li>
 *   <li>solo se apela una pregunta abierta con nota, de una entrega calificada, dentro de los
 *   {@link AppealLimits#WINDOW} desde que se completo la nota;</li>
 *   <li>una sola apelacion por pregunta de cada intento, garantizada por un indice unico;</li>
 *   <li>el docente ve las apelaciones sin saber de que alumno son (HU56) y una ajena le da 404, igual que una
 *   inexistente;</li>
 *   <li>la nota nueva no se escribe aca: pasa por la recorreccion de {@link ManualCorrectionService#settle}, que
 *   deja el historial de HU34 y, si el motor ya tiene la nota, la rectificacion de HU54.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GradeAppealService {

    /** El 404 de una pregunta que no es una abierta de este intento. */
    private static final String NO_OPEN_QUESTION = "la pregunta no es una pregunta abierta de este intento";

    /** El 404 de una apelacion inexistente o de un contenido ajeno. */
    private static final String APPEAL_NOT_FOUND = "no existe la apelacion";

    /** Los 2 decimales de CI-69. */
    private static final int POINTS_SCALE = 2;

    /** Las apelaciones. */
    private final GradeAppealRepository appeals;

    /** La cola de correccion: el dueno del contenido y la sugerencia original. */
    private final ManualCorrectionRepository manualCorrections;

    /** La recorreccion de HU34, que asienta la nota nueva y la rectifica (HU54). */
    private final ManualCorrectionService corrections;

    /** El intento y su dueno (404 / 403). */
    private final DraftReadPort drafts;

    /** Para leer la consigna y la respuesta, guardadas como texto JSON. */
    private final JsonMapper mapper;

    /** Reloj de la aplicacion (CI-76). */
    private final Clock clock;

    /** Permisos de la entrega por curso. */
    private final ContentAccessGuard access;

    /** COR-05: serializa la resolucion con las modificaciones del puntaje apelado. */
    private final EvaluationRepository evaluations;

    /**
     * El alumno apela la nota de una pregunta abierta de un intento propio (HU122-CA1, CA2, CA3).
     *
     * @param organizationId HU112: the caller's organization, filtered in the predicate
     * @param studentId     el alumno del gateway
     * @param attemptId     el intento
     * @param itemVersionId la pregunta, la version que trae la revision del intento
     * @param reason        el motivo
     * @return la apelacion pendiente
     * @throws ResponseStatusException 404 si no existe el intento o la pregunta no es una abierta suya, 403 si
     *                                 el intento es de otro alumno, 409 si no tiene nota o ya se apelo, 422 si
     *                                 vencio el plazo
     */
    @Transactional
    public AppealResponse appeal(final UUID organizationId, final String studentId, final UUID attemptId,
                                 final Long itemVersionId,
                                 final String reason) {
        drafts.open(studentId, attemptId);
        final AppealTarget target = appeals.findTarget(organizationId, attemptId, itemVersionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, NO_OPEN_QUESTION));
        if (target.pointsObtained() == null || !EvaluationStatus.FINAL.equals(target.evaluationStatus())) {
            throw new TheoryException(TheoryErrorCode.THEORY_APPEAL_NOT_GRADED,
                    "la pregunta todavia no tiene nota: se puede apelar cuando la entrega este calificada");
        }
        final Instant now = clock.instant();
        final Instant completedAt = appeals.findGradeCompletedAt(target.evaluationId());
        if (completedAt == null) {
            // Una pregunta con nota siempre tiene su correccion fechada. Sin fecha no se puede contar el plazo, y
            // contarlo desde ahora lo dejaria abierto para siempre: se trata como vencido.
            log.warn("[HU122] Entrega calificada sin fecha de correccion | evaluationId={}", target.evaluationId());
            throw new TheoryException(TheoryErrorCode.THEORY_APPEAL_DEADLINE_PASSED,
                    "no se puede apelar: no se sabe cuando se publico la nota");
        }
        final Instant deadline = completedAt.plus(AppealLimits.WINDOW);
        if (!now.isBefore(deadline)) {
            throw new TheoryException(TheoryErrorCode.THEORY_APPEAL_DEADLINE_PASSED,
                    "vencio el plazo para apelar: son " + AppealLimits.WINDOW.toDays()
                            + " dias desde que se publico la nota", Map.of("deadline", deadline.toString()));
        }
        if (appeals.existsByManualCorrectionIdAndDeletedAtIsNull(target.correctionId())) {
            throw alreadyAppealed(null);
        }
        final GradeAppealEntity appeal = new GradeAppealEntity(UUID.randomUUID(), target.correctionId(), studentId,
                reason.strip(), target.pointsObtained().setScale(POINTS_SCALE), now);
        try {
            appeals.saveAndFlush(appeal);
        } catch (DataIntegrityViolationException race) {
            // Dos pedidos a la vez: el indice unico deja pasar uno solo.
            throw alreadyAppealed(race);
        }
        log.info("[HU122] Apelacion creada | appealId={} correctionId={}", appeal.getId(), target.correctionId());
        return toResponse(appeal, itemVersionId);
    }

    /**
     * Las apelaciones del alumno en un intento propio (HU122-CA4).
     *
     * @param organizationId HU112: the caller's organization, filtered in the predicate
     * @param studentId el alumno del gateway
     * @param attemptId el intento
     * @return las apelaciones, la mas vieja primero; vacio si no apelo nada
     */
    @Transactional(readOnly = true)
    public List<AppealResponse> mine(final UUID organizationId, final String studentId, final UUID attemptId) {
        drafts.open(studentId, attemptId);
        return appeals.findOfStudent(organizationId, studentId, attemptId).stream()
                .map(row -> toResponse(row.appeal(), row.itemVersionId()))
                .toList();
    }

    /**
     * Consulta acotada al curso autorizado y, opcionalmente, a todas las versiones de un desafio: el motor
     * solo conoce el primer contenido, asi que el front no puede filtrar por sus referencias.
     * @param organizationId HU112: the caller's organization
     * @param teacherId identidad
     * @param cohortId curso opcional
     * @param challengeId desafio opcional
     * @return resultado de la consulta
     */
    @Transactional(readOnly = true)
    public List<PendingAppealResponse> pending(final UUID organizationId, final String teacherId,
                                               final UUID cohortId, final UUID challengeId) {
        access.requireCourseReader(organizationId, cohortId, teacherId);
        final List<PendingAppealRow> rows = (cohortId == null
                ? appeals.findPendingOf(organizationId, teacherId, AppealStatus.PENDING)
                : appeals.findPendingInCourse(organizationId, cohortId, AppealStatus.PENDING)).stream()
                .filter(row -> challengeId == null || challengeId.equals(row.challengeId()))
                .toList();
        if (rows.isEmpty()) {
            return List.of();
        }
        final Map<UUID, ManualCorrectionEntity> entries = manualCorrections
                .findByIdIn(rows.stream().map(PendingAppealRow::correctionId).toList()).stream()
                .collect(Collectors.toMap(ManualCorrectionEntity::getId, Function.identity()));
        final Map<String, Map<Long, JsonNode>> answersBySnapshot = new HashMap<>();
        return rows.stream()
                .map(row -> {
                    final Map<Long, JsonNode> answers = answersBySnapshot.computeIfAbsent(
                            String.valueOf(row.answersSnapshot()),
                            key -> OpenAnswerTexts.responsesByVersion(mapper, row.answersSnapshot()));
                    return new PendingAppealResponse(row.appealId(), row.correctionId(), row.contentId(),
                            row.statement(),
                            OpenAnswerTexts.instructionsOrStatement(OpenAnswerTexts.read(mapper, row.payload()), row.statement()),
                            OpenAnswerTexts.answerText(answers.get(row.itemVersionId())), row.maxPoints(),
                            row.previousPoints(), row.gradeScale(), row.reason(), row.createdAt(),
                            CorrectionSuggestionView.of(mapper, entries.get(row.correctionId()), row.maxPoints()));
                })
                .toList();
    }

    /**
     * Conteo del curso o del docente, acotado a una version o a todas las versiones de un desafio.
     * Recibe uno solo de los dos: el controller rechaza el contenido y el desafio juntos.
     * @param organizationId HU112: the caller's organization
     * @param teacherId identidad
     * @param contentId contenido opcional
     * @param cohortId curso opcional
     * @param challengeId desafio opcional; cuenta todas sus versiones
     * @return conteo
     */
    @Transactional(readOnly = true)
    public PendingAppealCountResponse pendingCount(final UUID organizationId, final String teacherId,
                                                   final UUID contentId, final UUID cohortId,
                                                   final UUID challengeId) {
        access.requireCourseReader(organizationId, cohortId, teacherId);
        if (challengeId != null) {
            return new PendingAppealCountResponse(cohortId != null
                    ? appeals.countPendingInCourseChallenge(organizationId, cohortId, challengeId, AppealStatus.PENDING)
                    : appeals.countPendingOfChallenge(organizationId, teacherId, challengeId, AppealStatus.PENDING));
        }
        if (cohortId != null) {
            return new PendingAppealCountResponse(contentId == null
                    ? appeals.countPendingInCourse(organizationId, cohortId, AppealStatus.PENDING)
                    : appeals.countPendingInCourseContent(organizationId, cohortId, contentId,
                            AppealStatus.PENDING));
        }
        final long count = contentId == null
                ? appeals.countPendingOf(organizationId, teacherId, AppealStatus.PENDING)
                : appeals.countPendingOfContent(organizationId, teacherId, contentId, AppealStatus.PENDING);
        return new PendingAppealCountResponse(count);
    }

    /**
     * El docente resuelve una apelacion de un contenido propio (HU122-CA6, CA7, CA8).
     *
     * <p>La apelacion se bloquea primero: dos resoluciones a la vez se ordenan y la segunda la ve resuelta.
     * Al modificar, la nota pasa por {@link ManualCorrectionService#settle} en esta misma transaccion, con la
     * respuesta del docente como motivo: si la recorreccion falla (por ejemplo, una entrega vencida, HU82), la
     * apelacion sigue pendiente.</p>
     *
     * @param organizationId HU112: the caller's organization, filtered in the predicate
     * @param teacherId el docente del gateway
     * @param appealId  la apelacion
     * @param request   la decision, el puntaje y la respuesta
     * @return la apelacion resuelta
     * @throws ResponseStatusException 404 si no existe o es de un contenido ajeno, 409 si ya se resolvio, 400 si
     *                                 el puntaje falta, sobra o no cambia
     */
    @Transactional
    public ResolvedAppealResponse resolve(final UUID organizationId, final String teacherId, final UUID appealId,
                                          final ResolveAppealRequest request) {
        // HU112: an appeal of another organization answers the 404 of a missing one, before taking the lock.
        if (appeals.findOrganizationIdById(appealId).filter(owner -> !owner.equals(organizationId)).isPresent()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, APPEAL_NOT_FOUND);
        }
        final GradeAppealEntity appeal = appeals.lockById(appealId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, APPEAL_NOT_FOUND));
        final ManualCorrectionRepository.Target target = manualCorrections.findTarget(appeal.getManualCorrectionId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, APPEAL_NOT_FOUND));
        final var content = access.forEvaluation(target.evaluationId());
        requireReaderHidingAppeal(content, teacherId);
        access.requireCorrector(content, teacherId);
        if (!appeal.isPending()) {
            throw new TheoryException(TheoryErrorCode.THEORY_APPEAL_ALREADY_RESOLVED, "la apelacion ya fue resuelta");
        }
        // El minimo se mide sobre lo que se guarda: sin los espacios de los bordes.
        final String response = request.teacherResponse().strip();
        if (response.length() < AppealLimits.RESPONSE_MIN_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "teacher_response: appeal.teacher_response.too_short");
        }
        if (request.decision() == AppealDecision.UPHELD) {
            uphold(appeal, target, request, teacherId, response);
        } else {
            modify(appeal, target, request, teacherId, response);
        }
        log.info("[HU122] Apelacion resuelta | appealId={} estado={}", appealId, appeal.getStatus());
        return new ResolvedAppealResponse(appeal.getId(), appeal.getStatus(), appeal.getPreviousPoints(),
                appeal.getNewPoints(), appeal.getResolvedAt());
    }

    /**
     * COR-05: mantiene la nota solo si sigue siendo la apelada, releida con la evaluacion bloqueada; si otra
     * correccion la cambio, 409 para que el docente la revise.
     * @param appeal    la apelacion bloqueada
     * @param target    la correccion apelada
     * @param request   la decision, sin puntaje
     * @param teacherId el docente
     * @param response  la respuesta ya recortada
     */
    private void uphold(final GradeAppealEntity appeal, final ManualCorrectionRepository.Target target,
                        final ResolveAppealRequest request, final String teacherId, final String response) {
        if (request.points() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "points: appeal.points.not_allowed");
        }
        evaluations.lockById(target.evaluationId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, APPEAL_NOT_FOUND));
        final BigDecimal currentPoints = manualCorrections.findTarget(appeal.getManualCorrectionId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, APPEAL_NOT_FOUND)).pointsObtained();
        if (currentPoints == null || currentPoints.compareTo(appeal.getPreviousPoints()) != 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "el puntaje apelado cambio: revise la correccion antes de resolver");
        }
        appeal.uphold(teacherId, response, clock.instant());
    }

    /**
     * Recorrige la respuesta con el puntaje nuevo en esta misma transaccion y registra la apelacion modificada.
     * @param appeal    la apelacion bloqueada
     * @param target    la correccion apelada
     * @param request   la decision con el puntaje nuevo
     * @param teacherId el docente
     * @param response  la respuesta ya recortada
     */
    private void modify(final GradeAppealEntity appeal, final ManualCorrectionRepository.Target target,
                        final ResolveAppealRequest request, final String teacherId, final String response) {
        final BigDecimal points = request.points();
        if (points == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "points: appeal.points.required");
        }
        if (target.pointsObtained() != null && target.pointsObtained().compareTo(points) == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "points: appeal.points.unchanged");
        }
        corrections.settle(teacherId, appeal.getManualCorrectionId(), points, response);
        appeal.modify(points.setScale(POINTS_SCALE), teacherId, response, clock.instant());
    }

    /**
     * A reader-less teacher gets the 404 of a missing appeal, not the 403 that would confirm it exists.
     * @param content content of the appealed evaluation
     * @param teacherId teacher asking
     */
    private void requireReaderHidingAppeal(final ContentEntity content, final String teacherId) {
        try {
            access.requireReader(content, teacherId);
        } catch (ResponseStatusException denied) {
            if (denied.getStatusCode().value() == HttpStatus.FORBIDDEN.value()) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, APPEAL_NOT_FOUND, denied);
            }
            throw denied;
        }
    }

    private static TheoryException alreadyAppealed(final Throwable cause) {
        return new TheoryException(TheoryErrorCode.THEORY_APPEAL_ALREADY_EXISTS,
                "la pregunta ya tiene una apelacion: se permite una por pregunta", Map.of(), cause);
    }

    private static AppealResponse toResponse(final GradeAppealEntity appeal, final Long itemVersionId) {
        return new AppealResponse(appeal.getId(), itemVersionId, appeal.getStatus(), appeal.getReason(),
                appeal.getPreviousPoints(), appeal.getNewPoints(), appeal.getTeacherResponse(), appeal.getCreatedAt(),
                appeal.getResolvedAt());
    }
}
