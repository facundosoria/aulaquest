package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CorrectionSuggestionSettings;
import ar.edu.utn.frc.tup.p4.configs.ManualCorrectionDeadline;
import ar.edu.utn.frc.tup.p4.dtos.corrections.CorrectionHistoryResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.GradeRectificationResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.PendingByContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.PendingCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.SettledCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.SettledAnswerResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.SettledVersionResponse;
import ar.edu.utn.frc.tup.p4.entities.CorrectionHistoryEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.AiOutcome;
import ar.edu.utn.frc.tup.p4.models.CorrectionReasons;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ReviewReason;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionHistoryRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeRectificationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.PendingRow;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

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
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * La cola de correccion manual del profesor (HU36, HU56) y su auditoria (HU34).
 *
 * <p>Lo que se corrige y como se calcula la nota es de HU33: al cerrar, cada pregunta que
 * necesita un profesor queda en {@code evaluation_item} como {@code PENDING}, y
 * {@link ManualGradingService#recordScore} asienta cada puntaje y consolida la nota. Este
 * servicio le da a cada pregunta pendiente un id anonimo, arma la cola del profesor y
 * comprueba que la correccion sea suya antes de delegar. La cola nunca expone al alumno ni
 * al intento (HU56, CI-75). Toda correccion asienta una fila inmutable en el historial (HU34).</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ManualCorrectionService {

    /** El 404 de una correccion que no esta en la cola. */
    private static final String CORRECTION_NOT_FOUND = "no existe la correccion";

    /** Los 2 decimales que pide CI-69. */
    private static final int POINTS_SCALE = 2;

    /**
     * HU96: el autor que queda en el historial cuando el sistema asienta la sugerencia de la IA porque el
     * profesor no la cambio a tiempo.
     */
    public static final String SYSTEM_ACTOR = "SYSTEM";

    /** HU91: el 409 de aceptar una respuesta que no tiene sugerencia. */
    private static final String NO_SUGGESTION = "la respuesta no tiene sugerencia para aceptar";

    /** La cola persistida: los ids anonimos. */
    private final ManualCorrectionRepository corrections;

    /** El detalle por pregunta, donde HU33 deja lo pendiente. */
    private final EvaluationItemRepository evaluationItems;

    /** Historial auditado e inmutable de correcciones (HU34). */
    private final CorrectionHistoryRepository historyRepository;

    /** HU33: el unico punto que asienta un puntaje manual y consolida la nota. */
    private final ManualGradingService manualGrading;

    /** Para leer las respuestas, la consigna y la rubrica, guardadas como texto JSON. */
    private final JsonMapper mapper;

    /** Reloj en microsegundos: el instante que se guarda es el que se lee despues. */
    private final Clock clock;

    /** CI-68 (HU52): para mostrar la rubrica de la version vigente de cada pregunta. */
    private final ItemVersionRepository versions;

    /** HU82: cuando una correccion vence pronto. */
    private final ManualCorrectionDeadline deadline;

    /** HU91: marca que respuestas abiertas esperan la sugerencia del Tema 07. */
    private final CorrectionSuggestionService suggestions;

    /** HU54: los cambios de la nota del desafio. */
    private final GradeRectificationRepository rectificationRepository;

    /** CI-75 / HU56: servicio de respuestas asentadas. */
    private final SettledAnswersService settledAnswers;

    /** Lectura y correccion segun el curso de la entrega. */
    private final ContentAccessGuard access;

    /** Re-analisis: el tope de re-analisis por respuesta que ve la cola. */
    private final CorrectionSuggestionSettings suggestionSettings;

    /**
     * CI-75 / HU56: lista las respuestas con nota de un contenido propio, sin datos de identidad o tiempos.
     * La consigna es la vista y la rubrica sigue el criterio vigente de CI-68, igual que la cola pendiente.
     *
     * @param organizationId organization that owns the content
     * @param teacherId profesor del gateway
     * @param contentId contenido solicitado
     * @return respuestas anonimas ordenadas por correction_id; vacio para un contenido ajeno o inexistente
     */
    @Transactional(readOnly = true)
    public List<SettledAnswerResponse> settled(final UUID organizationId, final String teacherId, final UUID contentId) {
        return settledAnswers.settled(organizationId, teacherId, contentId);
    }

    /**
     * Respuestas asentadas del curso solicitado.
     * @param organizationId organization that owns the content
     * @param teacherId lector
     * @param contentId version
     * @param cohortId curso opcional
     * @return respuestas anonimas
     */
    @Transactional(readOnly = true)
    public List<SettledAnswerResponse> settled(final UUID organizationId, final String teacherId,
                                               final UUID contentId, final UUID cohortId) {
        return settledAnswers.settled(organizationId, teacherId, contentId, cohortId);
    }

    /**
     * Versiones del cuestionario de un desafio con intentos en el curso.
     * @param organizationId organizacion de quien consulta
     * @param userId lector
     * @param challengeId desafio del motor
     * @param cohortId curso
     * @return versiones con intentos, de la mas nueva a la mas vieja
     */
    public List<SettledVersionResponse> settledVersions(final UUID organizationId, final String userId,
                                                        final UUID challengeId, final UUID cohortId) {
        return settledAnswers.versions(organizationId, userId, challengeId, cohortId);
    }

    /**
     * Decision del usuario 2026-10-25 / CI-75: asigna UUID aleatorios persistidos a las cortas ya corregidas.
     * Corre al cerrar, sin pedir sugerencias ni agregar pendientes de correccion.
     *
     * @param evaluation evaluacion con el detalle automatico ya persistido
     */
    public void registerSettledShortAnswers(final EvaluationEntity evaluation) {
        settledAnswers.registerSettledShortAnswers(evaluation);
    }

    /**
     * Le da un id anonimo a cada pregunta que la entrega dejo {@code PENDING}. Se llama dentro
     * de la transaccion del cierre, despues de guardar el detalle: si el cierre falla, la cola
     * tampoco queda a medias. Una entrega sin pendientes (inmediata, o sin respuestas) no encola nada.
     *
     * <p>HU91: en la misma transaccion, cada respuesta abierta queda esperando la sugerencia del Tema 07.
     * El pedido sale despues, desde un barrido: el alumno nunca lo espera.</p>
     *
     * @param evaluation la evaluacion cerrada, con su id y su detalle ya guardado
     */
    public void enqueue(final EvaluationEntity evaluation) {
        if (!EvaluationStatus.PENDING.equals(evaluation.getStatus())) {
            return;
        }
        final List<ManualCorrectionEntity> entries = evaluationItems.findByEvaluationId(evaluation.getId()).stream()
                .filter(item -> EvaluationStatus.PENDING.equals(item.getStatus()))
                .map(item -> new ManualCorrectionEntity(UUID.randomUUID(), item.getId(), evaluation.getClosedAt()))
                .toList();
        // El id es asignado, asi que saveAll hace merge y devuelve otras instancias: se marcan esas.
        suggestions.prepare(corrections.saveAll(entries));
        log.info("[HU36] Entregas encoladas para correccion manual | evaluationId={} preguntas={}",
                evaluation.getId(), entries.size());
    }

    /**
     * Lo pendiente de los contenidos de un profesor, del mas antiguo al mas nuevo (HU36-CA1).
     *
     * <p>CI-68 (HU52): la rubrica es la de la version <strong>vigente</strong> de la pregunta, la
     * misma regla con la que corrige el motor ({@link ItemVersionEntity#gradingVersion()}). El
     * enunciado y la consigna siguen siendo los que vio el alumno, que es lo que contesto, y la
     * respuesta se busca en el snapshot por esa misma version vista. Si la pregunta se vuelve a
     * editar mientras espera, rige la vigente al abrir la cola.</p>
     *
     * @param organizationId HU112: the caller's organization
     * @param teacherId el profesor que trajo el gateway
     * @return las respuestas abiertas que esperan su nota, sin datos del alumno
     */
    @Transactional(readOnly = true)
    public List<PendingCorrectionResponse> pending(final UUID organizationId, final String teacherId) {
        return pending(organizationId, teacherId, null);
    }

    /**
     * Consulta acotada al curso autorizado.
     * @param organizationId HU112: the caller's organization
     * @param teacherId identidad
     * @param cohortId curso opcional
     * @return resultado de la consulta
     */
    @Transactional(readOnly = true)
    public List<PendingCorrectionResponse> pending(final UUID organizationId, final String teacherId,
                                                   final UUID cohortId) {
        access.requireCourseReader(organizationId, cohortId, teacherId);
        final Instant now = clock.instant();
        final List<PendingRow> rows = cohortId == null
                ? corrections.findPendingOf(organizationId, teacherId, now)
                : corrections.findPendingInCourse(organizationId, cohortId, now);
        return responsesOf(rows, Map.of(), now);
    }

    /**
     * Arma la respuesta de cada fila de la cola (HU36-CA1). La usa tambien {@link GradedCorrectionQueue} (HU123).
     *
     * @param rows   las filas, en el orden de la cola
     * @param scores HU123: la nota de las ya corregidas por id; vacio para la cola de siempre
     * @param now    el instante de la consulta
     * @return una respuesta por fila, sin datos del alumno
     */
    List<PendingCorrectionResponse> responsesOf(final List<PendingRow> rows, final Map<UUID, BigDecimal> scores,
                                                final Instant now) {
        final Map<Long, ItemVersionEntity> gradingVersions = gradingVersionsOf(rows);
        final Map<String, Map<Long, JsonNode>> answersBySnapshot = new HashMap<>();
        final Map<UUID, ManualCorrectionEntity> suggestionsById = suggestionsOf(rows);
        return rows.stream()
                .map(row -> {
                    final Map<Long, JsonNode> answers = answersBySnapshot.computeIfAbsent(
                            String.valueOf(row.answersSnapshot()), key -> responsesByVersion(row.answersSnapshot()));
                    final ItemVersionEntity gradingVersion = gradingVersions.get(row.itemVersionId());
                    final String criterion = gradingVersion == null ? row.criterion() : gradingVersion.getCriterion();
                    final ManualCorrectionEntity entry = suggestionsById.get(row.id());
                    final BigDecimal score = scores.get(row.id());
                    // Re-analisis: la misma regla que aplica el pedido, para que el boton solo se vea si se puede.
                    // Review PR #209: el plazo no se vuelve a mirar aca porque la consulta de la cola ya excluye lo
                    // vencido con el mismo corte del pedido (QUEUE_STILL_OPEN: finalize_at o correction_due_at) y las
                    // entregas EXPIRED; mirar solo correction_due_at seria un criterio distinto.
                    final ReanalysisAvailability reanalysis = new ReanalysisAvailability(score != null, false,
                            gradingVersion != null && gradingVersion.isAiCorrection(),
                            ReanalysisAvailability.aiOutcomeOf(mapper, entry), suggestionSettings.maxReanalyses());
                    return new PendingCorrectionResponse(row.id(), row.contentId(), row.challengeId(), row.statement(),
                            OpenAnswerTexts.instructionsOrStatement(read(row.payload()), row.statement()),
                            text(read(criterion).path("rubric")),
                            row.points(), answerText(answers.get(row.itemVersionId())), row.gradeScale(),
                            deadline.isDueSoon(row.correctionDueAt(), now),
                            CorrectionSuggestionView.of(mapper, entry, row.points()),
                            isHandedToAi(entry), row.integrityFlags(),
                            score, score == null || entry == null ? null : entry.getTeacherFeedback(), row.studentId(),
                            reanalysis.viewOf(entry));
                })
                .toList();
    }

    /**
     * CI-68 (HU52) - La version con la que se corrige cada version vista de la cola, una vez por version
     * distinta: la cola repite la misma pregunta en cada entrega que la espera. De ella salen el criterio vigente y,
     * para el re-analisis, la marca {@code ai_correction} (la misma regla que lee el pedido al Tema 07).
     *
     * @param rows las filas de la cola
     * @return la version con la que se corrige, por {@code itemVersionId} visto
     */
    private Map<Long, ItemVersionEntity> gradingVersionsOf(final List<PendingRow> rows) {
        final Set<Long> seenIds = rows.stream().map(PendingRow::itemVersionId).collect(Collectors.toSet());
        if (seenIds.isEmpty()) {
            return Map.of();
        }
        return versions.findAllByIdInFetchingItem(seenIds).stream()
                .collect(Collectors.toMap(ItemVersionEntity::getId, ItemVersionEntity::gradingVersion));
    }

    /**
     * HU96 - Si la respuesta ya paso a manos de la IA porque vencio el plazo del profesor.
     *
     * @param entry la entrada de la cola, o {@code null}
     * @return {@code true} si tiene marcado el traspaso
     */
    private static boolean isHandedToAi(final ManualCorrectionEntity entry) {
        return entry != null && entry.getHandedToAiAt() != null;
    }

    /**
     * HU91 - Las entradas de la cola de estas filas, con su sugerencia.
     *
     * @param rows las filas de la cola
     * @return la entrada por id
     */
    private Map<UUID, ManualCorrectionEntity> suggestionsOf(final List<PendingRow> rows) {
        if (rows.isEmpty()) {
            return Map.of();
        }
        return corrections.findByIdIn(rows.stream().map(PendingRow::id).toList()).stream()
                .collect(Collectors.toMap(ManualCorrectionEntity::getId, Function.identity()));
    }

    /**
     * D21 - La fraccion del maximo que sugiere la entrada (el {@code score} de la IA, o la cobertura de una parcial
     * lexica), para asentar el mismo puntaje que ve el profesor al aceptar.
     *
     * @param correction la entrada de la cola
     * @return la fraccion de 0 a 1, o {@code null} para la decision binaria
     */
    private Double suggestionScore(final ManualCorrectionEntity correction) {
        return SuggestedScore.fraction(read(correction.getSuggestionDetail()), correction);
    }

    /**
     * Cuantas respuestas esperan nota en cada contenido del profesor (HU36, extra), para que
     * sepa por donde empezar.
     *
     * @param organizationId HU112: the caller's organization
     * @param teacherId el profesor que trajo el gateway
     * @return un conteo por contenido con pendientes, el que mas espera primero
     */
    @Transactional(readOnly = true)
    public List<PendingByContentResponse> pendingByContent(final UUID organizationId, final String teacherId) {
        return pendingByContent(organizationId, teacherId, null);
    }

    /**
     * Consulta acotada al curso autorizado.
     * @param organizationId HU112: the caller's organization
     * @param teacherId identidad
     * @param cohortId curso opcional
     * @return resultado de la consulta
     */
    @Transactional(readOnly = true)
    public List<PendingByContentResponse> pendingByContent(final UUID organizationId, final String teacherId,
                                                           final UUID cohortId) {
        access.requireCourseReader(organizationId, cohortId, teacherId);
        final var counts = cohortId == null
                ? corrections.countPendingOf(organizationId, teacherId, clock.instant())
                : corrections.countPendingInCourse(organizationId, cohortId, clock.instant());
        return counts.stream()
                .map(count -> new PendingByContentResponse(count.contentId(), count.challengeId(), count.pending(),
                        count.nextDueAt(), count.nextTeacherDueAt(), count.nextEditableUntil()))
                .toList();
    }

    /**
     * Asienta o modifica la nota de una respuesta abierta y asienta la auditoria inmutable (HU36-CA2, HU34-CA1, CA2).
     *
     * <p>Solo corrige el profesor dueno del contenido. Si la pregunta ya tenia nota, el motivo es
     * obligatorio con al menos 5 caracteres (HU34-CA2); sin motivo se rechaza con 400 y no altera la nota.
     * Toda correccion manual asienta una fila de auditoria (HU34-CA1).</p>
     *
     * @param teacherId    el profesor que trajo el gateway
     * @param correctionId la respuesta a corregir
     * @param points       la nota, entre 0 y el puntaje de la pregunta, con hasta 2 decimales
     * @param reason       motivo del cambio o correccion
     * @param feedback     HU121: la devolucion que ve el alumno, o {@code null} para conservar la anterior
     * @return la nota asentada y si con esa nota quedo calculada la del desafio
     * @throws ResponseStatusException 404 si no existe, 403 si es de un contenido ajeno, 400 si falta el motivo
     *                                 al modificar una nota existente o la nota esta fuera de rango
     */
    @Transactional
    public SettledCorrectionResponse settle(final String teacherId, final UUID correctionId,
                                            final BigDecimal points, final String reason, final String feedback) {
        final ManualCorrectionRepository.Target target = corrections.findTarget(correctionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, CORRECTION_NOT_FOUND));
        access.requireCorrector(access.forEvaluation(target.evaluationId()), teacherId);

        final BigDecimal initialPreviousPoints = target.pointsObtained();
        final boolean isModification = initialPreviousPoints != null;

        final EvaluationEntity evaluation;
        final BigDecimal previousPoints;
        if (isModification) {
            final ManualGradingService.ManualCorrectionUpdate update = manualGrading.updateScore(
                    target.evaluationId(), target.contentItemId(), points, reason, teacherId);
            evaluation = update.evaluation();
            previousPoints = update.previousPoints();
            if (!update.modified()) {
                applyFeedback(correctionId, feedback, null);
                final boolean graded = EvaluationStatus.FINAL.equals(evaluation.getStatus());
                return new SettledCorrectionResponse(correctionId, points.setScale(POINTS_SCALE), graded);
            }
        } else {
            final ManualGradingService.ManualCorrectionRecord record = manualGrading.recordScore(
                    target.evaluationId(), target.contentItemId(), points);
            evaluation = record.evaluation();
            previousPoints = null;
            if (!record.modified()) {
                applyFeedback(correctionId, feedback, null);
                final boolean graded = EvaluationStatus.FINAL.equals(evaluation.getStatus());
                return new SettledCorrectionResponse(correctionId, points.setScale(POINTS_SCALE), graded);
            }
        }

        final SettledCorrectionResponse settled = recordDecision(teacherId, correctionId, evaluation, previousPoints,
                points, reason);
        // HU121: una nota puesta a mano no cuenta como corregida con IA, aunque hubiera una sugerencia delante.
        applyFeedback(correctionId, feedback, Boolean.FALSE);
        return settled;
    }

    /**
     * HU121 - Guarda la devolucion del docente y la marca de ayuda de la IA en la entrada de la cola.
     *
     * @param correctionId la respuesta
     * @param feedback     la devolucion, o {@code null} para conservar la anterior
     * @param aiAssisted   la marca, o {@code null} para conservarla
     */
    private void applyFeedback(final UUID correctionId, final String feedback, final Boolean aiAssisted) {
        if ((feedback == null || feedback.isBlank()) && aiAssisted == null) {
            return;
        }
        corrections.findById(correctionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, CORRECTION_NOT_FOUND))
                .recordFeedback(feedback, aiAssisted);
    }

    /**
     * Asienta quien corrigio y la fila inmutable del historial, una vez que {@link ManualGradingService} ya
     * guardo la nota con la evaluacion bloqueada. Lo comparten {@link #settle}, {@link #acceptSuggestion} y
     * {@link BulkRectificationService}.
     *
     * @param teacherId      el profesor que decidio
     * @param correctionId   la respuesta
     * @param evaluation     la evaluacion, con su nota consolidada si ya no queda nada pendiente
     * @param previousPoints la nota anterior, o {@code null} en la primera correccion
     * @param points         la nota nueva
     * @param reason         el motivo, o {@code null}
     * @return la nota asentada y si con esa nota quedo calculada la del desafio
     */
    SettledCorrectionResponse recordDecision(final String teacherId, final UUID correctionId,
                                                     final EvaluationEntity evaluation, final BigDecimal previousPoints,
                                                     final BigDecimal points, final String reason) {
        final ManualCorrectionEntity correction = corrections.findById(correctionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, CORRECTION_NOT_FOUND));
        // Review PR #209: markCorrected tambien descarta un re-analisis en curso.
        correction.markCorrected(teacherId, clock.instant());

        final CorrectionHistoryEntity historyEntry = new CorrectionHistoryEntity(
                correctionId,
                teacherId,
                previousPoints,
                points.setScale(POINTS_SCALE),
                CorrectionReasons.blankToNull(reason),
                clock.instant()
        );
        // HU91-CA2: la sugerencia que el profesor tenia delante queda junto a su decision, con el puntaje ponderado
        // por el score de la IA (D21) cuando lo hubo, el mismo que mostraba la cola.
        if (correction.hasSuggestion()) {
            historyEntry.withSuggestion(correction.getSuggestionCorrect(), correction.getSuggestionReason(),
                    SuggestedScore.points(maxPointsOf(correction), suggestionScore(correction),
                            Boolean.TRUE.equals(correction.getSuggestionCorrect())));
        }
        historyRepository.save(historyEntry);

        final boolean graded = EvaluationStatus.FINAL.equals(evaluation.getStatus());
        log.info("[HU36/HU34] Respuesta corregida y auditada | correctionId={} previa={} nueva={} desafioCalificado={}",
                correctionId, previousPoints, points, graded);
        return new SettledCorrectionResponse(correctionId, points.setScale(POINTS_SCALE), graded);
    }

    /**
     * HU91-CA2 - El profesor acepta la sugerencia del Tema 07: asienta el puntaje sugerido, el completo si
     * era correcta y 0 si no, y la decision queda en el historial con el autor y la sugerencia original.
     *
     * <p>Solo para una respuesta todavia sin nota: para cambiar una nota ya puesta, el profesor la corrige
     * con su motivo (HU34-CA2). Rigen las mismas reglas que en {@link #settle}: dueno del contenido y plazo.
     * Que ya tenga nota se mira con la evaluacion bloqueada, dentro de {@link ManualGradingService#recordScore}:
     * si otra correccion gano la carrera, da 409 y no una recorreccion sin motivo (review, punto 2). Aceptar
     * dos veces el mismo puntaje no cambia nada.</p>
     *
     * <p>HU121: la devolucion que ve el alumno es solo la que manda el docente; si no manda ninguna, queda
     * vacia. La {@code justification} de la IA nunca llega al alumno. La respuesta cuenta como
     * corregida con IA solo si la sugerencia fue {@code ai_outcome: APPLIED}.</p>
     *
     * @param teacherId    el profesor que trajo el gateway
     * @param correctionId la respuesta a corregir
     * @param feedback     HU121: la devolucion del docente, o {@code null} para no dejar ninguna
     * @return la nota asentada y si con esa nota quedo calculada la del desafio
     * @throws ResponseStatusException 404 si no existe, 403 si es de un contenido ajeno, 409 si no tiene
     *                                 sugerencia, ya tiene nota o vencio el plazo
     */
    @Transactional
    public SettledCorrectionResponse acceptSuggestion(final String teacherId, final UUID correctionId,
                                                      final String feedback) {
        final ManualCorrectionRepository.Target target = corrections.findTarget(correctionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, CORRECTION_NOT_FOUND));
        access.requireCorrector(access.forEvaluation(target.evaluationId()), teacherId);
        final ManualCorrectionEntity correction = corrections.findById(correctionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, CORRECTION_NOT_FOUND));
        if (!correction.hasSuggestion()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, NO_SUGGESTION);
        }
        final ManualGradingService.ManualCorrectionRecord record = manualGrading.recordSuggestedScore(
                target.evaluationId(), target.contentItemId(), suggestionScore(correction),
                Boolean.TRUE.equals(correction.getSuggestionCorrect()));
        final BigDecimal points = record.pointsObtained();
        final JsonNode detail = read(correction.getSuggestionDetail());
        final boolean applied = AiOutcome.ofDetail(detail) == AiOutcome.APPLIED;
        if (!record.modified()) {
            // Aceptar otra vez la misma nota no cambia el historial, pero si guarda la devolucion nueva, igual que settle.
            correction.recordFeedback(feedback, null);
            final boolean graded = EvaluationStatus.FINAL.equals(record.evaluation().getStatus());
            return new SettledCorrectionResponse(correctionId, points, graded);
        }
        final SettledCorrectionResponse settled = recordDecision(teacherId, correctionId, record.evaluation(), null,
                points, null);
        // HU121: el alumno ve solo el texto que escribio el docente. La justification de la IA es solo para el
        // docente (contrato del corrector, regla 3) y nunca se copia como devolucion.
        correction.recordFeedback(feedback, applied);
        return settled;
    }

    /**
     * Acepta la sugerencia sin devolucion: el alumno no ve ningun texto de la correccion.
     *
     * @param teacherId    el profesor que trajo el gateway
     * @param correctionId la respuesta a corregir
     * @return la nota asentada
     */
    @Transactional
    public SettledCorrectionResponse acceptSuggestion(final String teacherId, final UUID correctionId) {
        return acceptSuggestion(teacherId, correctionId, null);
    }

    /**
     * HU96-CA2 - El sistema asienta la sugerencia de la IA de una respuesta porque vencio el plazo del
     * profesor y nadie la cambio. Es la misma decision que {@link #acceptSuggestion}, con el autor
     * {@link #SYSTEM_ACTOR} y la sugerencia original en el historial, pero sin el chequeo de dueno ni el corte
     * del profesor: lo llama solo el finalizador de la HU96, con la evaluacion ya bloqueada en su
     * transaccion, y la regla de que sugerencias se pueden asentar la decide {@link SuggestionPromotionPolicy}.
     *
     * @param evaluation    la evaluacion, ya bloqueada
     * @param correction    la entrada de la cola, con una sugerencia promovible
     * @param contentItemId la pregunta del contenido
     * @return la nota asentada y si con esa nota quedo calculada la del desafio
     */
    public SettledCorrectionResponse acceptSuggestionAsSystem(final EvaluationEntity evaluation,
                                                              final ManualCorrectionEntity correction,
                                                              final Long contentItemId) {
        final ManualGradingService.ManualCorrectionRecord record = manualGrading.recordSystemSuggestedScore(
                evaluation, contentItemId, suggestionScore(correction),
                Boolean.TRUE.equals(correction.getSuggestionCorrect()));
        return recordDecision(SYSTEM_ACTOR, correction.getId(), record.evaluation(), null, record.pointsObtained(), null);
    }

    /**
     * Lo que vale la pregunta de una entrada de la cola.
     *
     * @param correction la entrada
     * @return el puntaje asignado en el contenido
     */
    private BigDecimal maxPointsOf(final ManualCorrectionEntity correction) {
        return evaluationItems.findById(correction.getEvaluationItemId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, CORRECTION_NOT_FOUND))
                .getPointsAssigned();
    }

    /**
     * Sobrecarga sin devolucion: conserva la que ya tuviera la respuesta.
     *
     * @param teacherId    el profesor que trajo el gateway
     * @param correctionId la respuesta a corregir
     * @param points       la nota asentada
     * @param reason       el motivo, o {@code null}
     * @return la nota asentada
     */
    @Transactional
    public SettledCorrectionResponse settle(final String teacherId, final UUID correctionId,
                                            final BigDecimal points, final String reason) {
        return settle(teacherId, correctionId, points, reason, null);
    }

    /**
     * Sobrecarga de conveniencia para asentar correcciones sin motivo (primera correccion).
     *
     * @param teacherId    el profesor que trajo el gateway
     * @param correctionId la respuesta a corregir
     * @param points       la nota asentada
     * @return la nota asentada
     */
    @Transactional
    public SettledCorrectionResponse settle(final String teacherId, final UUID correctionId,
                                            final BigDecimal points) {
        return settle(teacherId, correctionId, points, null);
    }

    /**
     * Consulta el historial auditado e inmutable de una correccion manual (HU34-CA1, CA3, Task #4797).
     *
     * <p>Permitido para el profesor dueno del contenido y para cualquier ADMIN. Si la correccion
     * no existe da 404; si es de un contenido ajeno y quien llama no es ADMIN da 403.</p>
     *
     * @param userId       el identificador de quien llama (profesor o admin)
     * @param isAdmin      si quien llama tiene rol ADMIN
     * @param correctionId la correccion manual a consultar
     * @return listado de registros ordenados de mas antiguo a mas reciente
     */
    @Transactional(readOnly = true)
    public List<CorrectionHistoryResponse> history(final String userId, final boolean isAdmin,
                                                   final UUID correctionId) {
        visibleTarget(userId, isAdmin, correctionId);
        return historyRepository.findByManualCorrectionIdOrderByCreatedAtAscIdAsc(correctionId).stream()
                .map(row -> new CorrectionHistoryResponse(
                        row.getId(),
                        row.getManualCorrectionId(),
                        row.getTeacherId(),
                        row.getPreviousPoints(),
                        row.getNewPoints(),
                        row.getReason(),
                        row.getCreatedAt(),
                        row.getSuggestionCorrect(),
                        ReviewReason.of(row.getSuggestionReason()),
                        row.getSuggestedPoints()))
                .toList();
    }

    /**
     * HU54 - Los cambios de la nota del desafio de la entrega de esta correccion, del mas viejo al mas
     * nuevo (contrato G04-Motor v0.4, §5.3). Lo ve quien puede ver el historial de la pregunta.
     *
     * @param userId       quien consulta, segun el gateway
     * @param isAdmin      si quien consulta es ADMIN
     * @param correctionId la correccion manual por la que se llega a la entrega
     * @return las rectificaciones, vacio si la nota nunca cambio
     * @throws ResponseStatusException 404 si no existe la correccion; 403 si es de un contenido ajeno
     */
    @Transactional(readOnly = true)
    public List<GradeRectificationResponse> rectifications(final String userId, final boolean isAdmin,
                                                           final UUID correctionId) {
        final ManualCorrectionRepository.Target target = visibleTarget(userId, isAdmin, correctionId);
        return rectificationRepository.findByEvaluationIdOrderByGradeRevisionAsc(target.evaluationId()).stream()
                .map(row -> new GradeRectificationResponse(row.getId(), row.getGradeRevision(), row.getPreviousGrade(),
                        row.getNewGrade(), row.getOrigin(), row.getReason(), row.getActorId(), row.getRectifiedAt()))
                .toList();
    }

    // HU34: el historial lo ve el profesor del contenido o un ADMIN.
    private ManualCorrectionRepository.Target visibleTarget(final String userId, final boolean isAdmin,
                                                            final UUID correctionId) {
        final ManualCorrectionRepository.Target target = corrections.findTarget(correctionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, CORRECTION_NOT_FOUND));
        if (!isAdmin) {
            access.requireReader(access.forEvaluation(target.evaluationId()), userId);
        }
        return target;
    }

    private Map<Long, JsonNode> responsesByVersion(final String answersJson) {
        return OpenAnswerTexts.responsesByVersion(mapper, answersJson);
    }

    private static String answerText(final JsonNode response) {
        return OpenAnswerTexts.answerText(response);
    }

    private static String text(final JsonNode node) {
        return OpenAnswerTexts.text(node);
    }

    private JsonNode read(final String json) {
        return OpenAnswerTexts.read(mapper, json);
    }

}
