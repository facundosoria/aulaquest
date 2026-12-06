package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.grading.RoscoPolicy;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptReviewBlank;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptReviewQuestion;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptReviewResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagResolutionEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.grading.impl.ClozeCorrector;
import ar.edu.utn.frc.tup.p4.models.AttemptAccess;
import ar.edu.utn.frc.tup.p4.models.AttemptResultStatus;
import ar.edu.utn.frc.tup.p4.models.CalculatedDrawResult;
import ar.edu.utn.frc.tup.p4.models.IntegrityResolutionAction;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.QuestionOutcome;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagResolutionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.services.impl.StudentContentReader;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * HU74 (tarea #8195) - "Ver mis respuestas": arma la revision de un intento ya entregado.
 *
 * <p>Reglas de seguridad, todas del lado del servidor:</p>
 * <ul>
 *   <li>el intento tiene que ser del alumno que trae el gateway (404 si no existe, 403 si es de otro),
 *   igual que {@code result}; la identidad nunca sale de un campo del pedido (CI-75);</li>
 *   <li>solo se revisa un intento entregado: sin evaluacion es 409 y no sale ninguna respuesta ni clave;</li>
 *   <li>la correccion (clave, {@code grading_*}, {@code blanks}, resultado y puntaje de cada pregunta y la
 *   devolucion) sale <strong>solo si {@link StudentCorrectionPolicy} la libera</strong>: intento corregido por
 *   completo ({@code GRADED}) y el Motor dice que, con la liberacion que eligio el profesor
 *   ({@code correction_release}), la correccion de ese intento ya es visible. Si no, la revision trae las
 *   respuestas del alumno, el estado y la nota general, pero nada de la correccion; una pregunta abierta nunca
 *   revela su criterio.</li>
 * </ul>
 *
 * <p>{@code submitted_answers_visible} es false solo con la liberacion {@code NEVER} (solo la nota), y
 * {@code correction_release} le dice al front por que la correccion esta retenida.</p>
 *
 * <p>La respuesta del alumno es la congelada en la evaluacion (no el borrador, que sigue legible para
 * {@code student-view} pero es mutable hasta la entrega). La clave y el puntaje por hueco salen del
 * mismo corrector con que se puntuo (CI-68, CI-69), no de una segunda regla.</p>
 *
 * <p>D22: la vista docente reutiliza esta proyeccion despues de verificar la autoria del contenido;
 * revela la clave durante la correccion y agrega nota vigente, historial y alertas.</p>
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.GodClass")
public class AttemptReviewService {

    /** Los 2 decimales que pide CI-69. */
    private static final int POINTS_SCALE = 2;

    /** Escala interna del cociente al llevar los puntos de un hueco a los de la pregunta. */
    private static final int RATIO_SCALE = 10;

    /** las acciones que dejan preguntas en cero por integridad. */
    private static final List<IntegrityResolutionAction> ANNULS =
            List.of(IntegrityResolutionAction.ANNUL_ITEM, IntegrityResolutionAction.ANNUL_ATTEMPT);

    /** Solo se revisa lo entregado. */
    private static final String NOT_SUBMITTED = "el intento todavia no se entrego";

    /** El intento y su dueno (404 / 403). */
    private final DraftReadPort drafts;

    /** La evaluacion del intento entregado. */
    private final EvaluationRepository evaluations;

    /** El contenido compuesto con sus preguntas. */
    private final ContentRepository contents;

    /** El puntaje por pregunta (HU32-CA5, HU36). */
    private final EvaluationItemRepository evaluationItems;

    /** Resuelve la clave y la respuesta como las uso la correccion (CI-68). */
    private final GradingService grading;

    /** El puntaje por hueco de un CLOZE. */
    private final ClozeCorrector clozeCorrector;

    /** El sorteo de las calculadas del intento (HU38). */
    private final CalculatedDrawService calculatedDraws;

    /** Para mostrar el resultado esperado de una calculada. */
    private final FormulaEvaluator formulas;

    /** Lectura de la clave guardada como texto JSON. */
    private final JsonMapper mapper;

    /** HU121: la devolucion del docente y la marca de ayuda de la IA de cada pregunta abierta. */
    private final ManualCorrectionRepository manualCorrections;

    /** Regla unica de la autoridad de la nota (O-6). */
    private final GradeRevisionService revisions;

    /** Bolsa de preguntas: las que recibio cada intento. */
    private final QuestionDrawService questionDraws;

    /** las alertas de la evaluacion, para saber a que version de pregunta apunta cada anulacion. */
    private final IntegrityFlagRepository integrityFlags;

    /** los asientos de anulacion (ANNUL_ITEM, ANNUL_ATTEMPT) vigentes de la evaluacion, sin los levantados. */
    private final IntegrityFlagResolutionRepository integrityResolutions;

    /** HU74: si el alumno ya puede ver la correccion de su intento. */
    private final StudentCorrectionPolicy correctionPolicy;

    /** Las lecturas cortas de solo lectura de la revision del alumno, separadas por la consulta al Motor. */
    private final ReadOnlyTransactions reads;

    /**
     * Arma la revision del intento propio. La consulta al Motor corre fuera de toda transaccion: primero se lee el
     * intento, despues se le pregunta al Motor y recien entonces se arma la revision, cada lectura en una transaccion
     * corta de solo lectura. Asi un Motor lento no retiene una conexion de la base.
     *
     * @param studentId el alumno que trae el gateway
     * @param attemptId el intento del motor
     * @return las preguntas con la respuesta del alumno, el puntaje y, si corresponde, la clave
     * @throws ResponseStatusException 404 si no existe el intento, 403 si es de otro alumno, 409 si no se entrego
     */
    public AttemptReviewResponse review(final String studentId, final UUID attemptId) {
        final ReviewTarget target = reads.execute(tx -> {
            final AttemptAccess attempt = drafts.open(studentId, attemptId);
            final EvaluationEntity evaluation = submittedEvaluation(attemptId);
            final ContentEntity content = contents.findById(attempt.contentId()).orElseThrow(() ->
                    new IllegalStateException("el intento " + attemptId + " apunta a un contenido que no existe"));
            return new ReviewTarget(attempt.contentId(), statusOf(evaluation), content.getOrganizationId(),
                    content.getChallengeId());
        });
        final StudentCorrectionPolicy.StudentCorrection decision = correctionPolicy.decide(target.status(),
                target.organizationId(), target.challengeId(), attemptId);
        return reads.execute(tx -> {
            final EvaluationEntity evaluation = submittedEvaluation(attemptId);
            final ContentEntity content = contents.findById(target.contentId()).orElseThrow(() ->
                    new IllegalStateException("el intento " + attemptId + " apunta a un contenido que no existe"));
            final boolean manuallyAdjusted = revisions.isManuallyAdjusted(evaluation);
            return assemble(attemptId, evaluation, content, decision, manuallyAdjusted);
        });
    }

    /**
     * Lo que hace falta para preguntarle al Motor, leido antes de soltar la conexion.
     *
     * @param contentId      el contenido del intento
     * @param status         el estado del intento, como en {@code result}
     * @param organizationId la organizacion del contenido
     * @param challengeId    el desafio del Motor del contenido
     */
    private record ReviewTarget(UUID contentId, AttemptResultStatus status, UUID organizationId, UUID challengeId) {
    }

    private EvaluationEntity submittedEvaluation(final UUID attemptId) {
        return evaluations.findByDeliveryId(attemptId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, NOT_SUBMITTED));
    }

    /**
     * D22 - La proyeccion docente de un intento entregado: la misma revision que ve el alumno, con la
     * clave y los puntajes siempre visibles. La autorizacion la hace quien llama.
     *
     * @param attemptId        el intento entregado
     * @param evaluation       su evaluacion
     * @param content          el contenido del profesor, ya autorizado
     * @param manuallyAdjusted si la nota vigente la fijo el profesor a mano
     * @return la revision con clave y puntajes
     */
    public AttemptReviewResponse teacherProjection(final UUID attemptId, final EvaluationEntity evaluation,
                                                   final ContentEntity content, final boolean manuallyAdjusted) {
        return assemble(attemptId, evaluation, content, StudentCorrectionPolicy.StudentCorrection.TEACHER,
                manuallyAdjusted);
    }

    /**
     * Arma la revision con la decision ya tomada.
     *
     * @param attemptId        el intento
     * @param evaluation       su evaluacion
     * @param content          su contenido
     * @param decision         HU74: lo que ve el alumno segun el Motor, o {@code TEACHER} para el profesor, que
     *                         siempre ve la correccion
     * @param manuallyAdjusted si la nota vigente la fijo el profesor a mano
     * @return la revision
     */
    private AttemptReviewResponse assemble(final UUID attemptId, final EvaluationEntity evaluation,
                                           final ContentEntity content,
                                           final StudentCorrectionPolicy.StudentCorrection decision,
                                           final boolean manuallyAdjusted) {
        final AttemptResultStatus status = statusOf(evaluation);
        final boolean teacher = decision == StudentCorrectionPolicy.StudentCorrection.TEACHER;
        final boolean released = decision.correctionVisible();
        final boolean submittedVisible = decision.submittedAnswersVisible();
        final Annulments annulments = annulmentsOf(evaluation);
        final List<AttemptReviewQuestion> questions = questions(content, evaluation,
                new ReviewedAttempt(attemptId, status, released, teacher, released, submittedVisible), released,
                annulments);
        return new AttemptReviewResponse(attemptId, status,
                status == AttemptResultStatus.GRADED ? evaluation.getGrade() : null,
                content.getGradeScale(), released, released, submittedVisible,
                decision.release() == null ? null : decision.release().name(), questions,
                manuallyAdjusted && (teacher || status == AttemptResultStatus.GRADED),
                submittedVisible && annulments.attempt());
    }

    /**
     * D22 - La revision que ve el profesor dueno del contenido: las mismas preguntas que ve el alumno, pero
     * siempre con el puntaje que haya y con la clave, porque el criterio es suyo. La autorizacion la hace quien
     * llama ({@code TeacherAttemptService}); aca no se vuelve a mirar al alumno.
     *
     * @param content    el contenido del profesor, ya autorizado
     * @param evaluation la entrega de ese contenido
     * @return el estado, la nota que haya y las preguntas con la respuesta del alumno, el puntaje y la clave
     */
    @Transactional(readOnly = true)
    public TeacherReview reviewForTeacher(final ContentEntity content, final EvaluationEntity evaluation) {
        final AttemptResultStatus status = statusOf(evaluation);
        final Annulments annulments = annulmentsOf(evaluation);
        final List<AttemptReviewQuestion> questions = questions(content, evaluation,
                new ReviewedAttempt(evaluation.getDeliveryId(), status, true, true, true, true), true, annulments);
        return new TeacherReview(status, questions, annulments.attempt());
    }

    /**
     * D22 - Lo que arma la revision para el profesor; el DTO lo completa quien llama, con el alumno.
     *
     * @param status    el estado del intento, el mismo que {@code result}
     * @param questions las preguntas, en el orden del contenido
     * @param annulled  true si el profesor anulo el intento entero por integridad
     */
    public record TeacherReview(AttemptResultStatus status, List<AttemptReviewQuestion> questions,
                                boolean annulled) {
    }

    /**
     * El estado de una entrega, con la misma regla que {@code result}.
     *
     * @param evaluation la entrega
     * @return su estado
     */
    public static AttemptResultStatus statusOf(final EvaluationEntity evaluation) {
        return AttemptResultStatus.fromEvaluation(evaluation.getStatus(), evaluation.getGrade(),
                evaluation.getEngineExpiredAt(), evaluation.getEngineRejectedAt());
    }

    /**
     * Las preguntas de la revision, compartidas por el alumno (HU74) y el profesor (D22).
     *
     * @param content    el contenido con sus preguntas
     * @param evaluation la entrega
     * @param attempt    el intento, su estado y la audiencia que puede ver la clave
     * @param withPoints si se muestra el puntaje por pregunta
     * @param annulments las anulaciones de integridad de la entrega
     * @return una pregunta por item, en el orden del contenido
     */
    private List<AttemptReviewQuestion> questions(final ContentEntity content, final EvaluationEntity evaluation,
                                                  final ReviewedAttempt attempt, final boolean withPoints,
                                                  final Annulments annulments) {
        final Map<Long, EvaluationItemEntity> scores = withPoints
                ? evaluationItems.findByEvaluationId(evaluation.getId()).stream().filter(score -> !score.isDeleted())
                        .collect(Collectors.toMap(EvaluationItemEntity::getContentItemId, Function.identity()))
                : Map.of();
        final Map<Long, JsonNode> responses = grading.savedResponses(evaluation.getAnswersSnapshot());
        final Map<Long, ManualCorrectionEntity> feedbacks = feedbacksOf(scores);
        // Bolsa de preguntas: solo las que recibio el intento.
        return questionDraws.questionsOf(attempt.attemptId(), content).stream()
                .filter(item -> !item.isDeleted())
                .map(item -> question(content, item, scores.get(item.getId()), responses, attempt,
                        feedbackOf(scores.get(item.getId()), feedbacks), annulments))
                .toList();
    }

    /**
     * Las anulaciones de integridad del intento, leidas de sus asientos de resolucion. Una anulacion de
     * intento alcanza a todas las preguntas; una de pregunta, solo a su version. El ultimo asiento de cada una es el
     * que vale.
     *
     * @param evaluation la entrega
     * @return las anulaciones de la evaluacion; {@link Annulments#NONE} si no tiene ninguna
     */
    private Annulments annulmentsOf(final EvaluationEntity evaluation) {
        final List<IntegrityFlagResolutionEntity> annuls = integrityResolutions
                .findVigentesByEvaluationIdAndActionIn(evaluation.getId(), ANNULS);
        if (annuls.isEmpty()) {
            return Annulments.NONE;
        }
        final Map<UUID, Long> versionByFlag = new HashMap<>();
        // Sin filtrar las bajas: un asiento ANNUL_ITEM de una alerta dada de baja igual dejo el puntaje en cero.
        for (final IntegrityFlagEntity flag : integrityFlags
                .findByEvaluationIdOrderByCreatedAtAscIdAsc(evaluation.getId())) {
            versionByFlag.put(flag.getId(), flag.getItemVersionId());
        }
        boolean attempt = false;
        String attemptReason = null;
        final Map<Long, String> items = new HashMap<>();
        for (final IntegrityFlagResolutionEntity annul : annuls) {
            if (IntegrityResolutionAction.ANNUL_ATTEMPT == annul.getAction()) {
                attempt = true;
                attemptReason = annul.getReason();
            } else {
                final Long version = versionByFlag.get(annul.getFlagId());
                if (version != null) {
                    items.put(version, annul.getReason());
                }
            }
        }
        return new Annulments(attempt, attemptReason, items);
    }

    /**
     * HU121 - Las entradas de la cola de las preguntas ya corregidas, por {@code evaluation_item}. Solo las
     * corregidas: una pregunta que espera al profesor no muestra devolucion.
     *
     * @param scores el puntaje por pregunta que se muestra
     * @return la entrada de la cola por id de {@code evaluation_item}
     */
    private Map<Long, ManualCorrectionEntity> feedbacksOf(final Map<Long, EvaluationItemEntity> scores) {
        final List<Long> corrected = scores.values().stream()
                .filter(score -> score.getPointsObtained() != null)
                .map(EvaluationItemEntity::getId)
                .toList();
        if (corrected.isEmpty()) {
            return Map.of();
        }
        return manualCorrections.findByEvaluationItemIdInAndDeletedAtIsNull(corrected).stream()
                .collect(Collectors.toMap(ManualCorrectionEntity::getEvaluationItemId, Function.identity()));
    }

    /**
     * HU121 - La entrada de la cola de una pregunta ya corregida, de donde sale su devolucion. Nunca la
     * justificacion de la IA, ni los terminos, ni el puntaje crudo: eso queda en la cola del profesor.
     *
     * @param score     el puntaje de la pregunta, o {@code null}
     * @param feedbacks las entradas de la cola de las preguntas corregidas
     * @return la devolucion y la marca, o {@link Feedback#NONE} si la pregunta no tiene devolucion para mostrar
     */
    private static Feedback feedbackOf(final EvaluationItemEntity score,
                                       final Map<Long, ManualCorrectionEntity> feedbacks) {
        final ManualCorrectionEntity entry = score == null ? null : feedbacks.get(score.getId());
        return entry == null ? Feedback.NONE : new Feedback(entry.getTeacherFeedback(), entry.isAiAssisted());
    }

    /**
     * HU121 - Lo que ve el alumno de la correccion de una pregunta.
     *
     * @param text       la devolucion del docente, o {@code null}
     * @param aiAssisted si la nota se asento aceptando una sugerencia aplicada por la IA
     */
    private record Feedback(String text, boolean aiAssisted) {
        /** Sin devolucion: la pregunta todavia no se corrigio o no es abierta. */
        static final Feedback NONE = new Feedback(null, false);
    }

    /**
     * El intento que se revisa, tal como lo necesita cada pregunta.
     *
     * @param attemptId el intento
     * @param status    su estado
     * @param revealed  si ya se muestran la nota y las respuestas correctas
     * @param teacher   si la audiencia es el profesor autor
     * @param correctionVisible si la audiencia puede ver los puntajes y el estado de cada pregunta (HU74)
     * @param submittedVisible  si se ve mas que la nota (todo salvo NEVER): marca de anulacion
     */
    private record ReviewedAttempt(UUID attemptId, AttemptResultStatus status, boolean revealed, boolean teacher,
                                   boolean correctionVisible, boolean submittedVisible) {
    }

    /**
     * Lo que el profesor anulo por integridad en una entrega.
     *
     * @param attempt       true si se anulo el intento entero (ANNUL_ATTEMPT), que alcanza a todas las preguntas
     * @param attemptReason el motivo de esa anulacion, o null
     * @param items         motivo por version de pregunta anulada con ANNUL_ITEM
     */
    private record Annulments(boolean attempt, String attemptReason, Map<Long, String> items) {
        /** Sin anulaciones. */
        static final Annulments NONE = new Annulments(false, null, Map.of());

        boolean annulled(final Long itemVersionId) {
            return attempt || items.containsKey(itemVersionId);
        }

        String reasonOf(final Long itemVersionId) {
            return attempt ? attemptReason : items.get(itemVersionId);
        }
    }

    private AttemptReviewQuestion question(final ContentEntity content, final ContentItemEntity item,
                                           final EvaluationItemEntity score, final Map<Long, JsonNode> responses,
                                           final ReviewedAttempt attempt, final Feedback feedback,
                                           final Annulments annulments) {
        final UUID attemptId = attempt.attemptId();
        final AttemptResultStatus status = attempt.status();
        final ItemVersionEntity version = item.getItemVersion();
        final JsonNode given = responses.get(version.getId());
        final boolean answered = given != null && !given.isNull() && !given.isMissingNode();
        // Sin la correccion liberada (HU74), la pregunta no lleva puntaje ni resultado: solo la respuesta del alumno.
        final boolean shown = attempt.correctionVisible();
        final BigDecimal obtained = shown && score != null ? score.getPointsObtained() : null;
        final BigDecimal possible = !shown ? null : score == null ? item.getPoints() : score.getPointsAssigned();
        final AnswerKey key = answerKey(content, item, given, answered, attempt);
        // Anulada por integridad: no revela la clave, asi que sigue a las respuestas del alumno (todo salvo NEVER).
        final boolean annulled = attempt.submittedVisible() && annulments.annulled(version.getId());
        // Con NEVER, o sin saber la liberacion, solo se ve la nota: tampoco viaja lo que respondio el alumno.
        final boolean responseShown = answered && attempt.submittedVisible();
        return new AttemptReviewQuestion(item.getOrder(), version.getId(), statementOf(version, attemptId),
                version.getType().name(), answered, responseShown ? given : null,
                shown ? outcomeOf(status, obtained, possible) : null,
                obtained, possible, key.correct(), key.gradingVersionId(), key.gradingPayload(), key.gradingResponse(),
                key.blanks(),
                feedback.text(), feedback.aiAssisted(),
                // El motivo es del profesor: el alumno ve la marca, nunca el texto.
                annulled, annulled && attempt.teacher() ? annulments.reasonOf(version.getId()) : null);
    }

    /**
     * Clave de la pregunta segun la audiencia; la abierta solo expone su criterio al profesor.
     * @param content contenido compuesto
     * @param item pregunta compuesta
     * @param given respuesta entregada
     * @param answered si hubo respuesta
     * @param attempt intento y audiencia
     * @return clave visible para esa audiencia
     */
    private AnswerKey answerKey(final ContentEntity content, final ContentItemEntity item, final JsonNode given,
                                final boolean answered, final ReviewedAttempt attempt) {
        final ItemVersionEntity version = item.getItemVersion();
        if (!attempt.revealed()) {
            return AnswerKey.EMPTY;
        }
        if (version.getType().needsTeacherReview()) {
            return attempt.teacher() ? new AnswerKey(read(version.getCriterion()), null, null, null, null)
                    : AnswerKey.EMPTY;
        }
        final Optional<GradingService.KeyedAnswer> keyed = grading.keyedAnswer(content, item,
                answered ? given : MissingNode.getInstance(), attempt.attemptId());
        final JsonNode correct = keyed.map(GradingService.KeyedAnswer::criterion).map(this::withExpectedValue)
                .orElseGet(() -> read(version.getCriterion()));
        final Long gradingVersionId = keyed.map(answer -> answer.version().getId()).orElse(null);
        final JsonNode gradingPayload = keyed.map(answer -> read(answer.version().getPayload())).orElse(null);
        final JsonNode gradingResponse = keyed.map(GradingService.KeyedAnswer::response).orElse(null);
        final List<AttemptReviewBlank> blanks = version.getType() == ItemType.CLOZE && keyed.isPresent()
                ? blanksOf(keyed.get(), item.getPoints()) : null;
        return new AnswerKey(correct, gradingVersionId, gradingPayload, gradingResponse, blanks);
    }

    /**
     * Datos de correccion que pueden omitirse en la vista del alumno.
     * @param correct clave de correccion
     * @param gradingVersionId version usada para corregir
     * @param gradingPayload payload de esa version
     * @param gradingResponse respuesta traducida a esa version
     * @param blanks puntaje por hueco
     */
    private record AnswerKey(JsonNode correct, Long gradingVersionId, JsonNode gradingPayload,
                             JsonNode gradingResponse, List<AttemptReviewBlank> blanks) {
        /** Sin clave cuando el alumno aun no puede verla. */
        private static final AnswerKey EMPTY = new AnswerKey(null, null, null, null, null);
    }

    /**
     * Como le fue en la pregunta. Sin puntaje es {@code PENDING}, salvo el intento entregado sin
     * respuestas, donde nada espera a un profesor y toda pregunta quedo sin contestar.
     *
     * @param status   el estado del intento
     * @param obtained lo obtenido, o null si no tiene puntaje
     * @param possible lo que valia
     * @return el resultado de la pregunta
     */
    static QuestionOutcome outcomeOf(final AttemptResultStatus status, final BigDecimal obtained,
                                     final BigDecimal possible) {
        if (status == AttemptResultStatus.NO_ANSWERS) {
            return QuestionOutcome.INCORRECT;
        }
        if (obtained == null) {
            return QuestionOutcome.PENDING;
        }
        if (obtained.signum() < 0) {
            return QuestionOutcome.PENALIZED;
        }
        if (obtained.signum() == 0) {
            return QuestionOutcome.INCORRECT;
        }
        return obtained.compareTo(possible) >= 0 ? QuestionOutcome.CORRECT : QuestionOutcome.PARTIAL;
    }

    /**
     * Los huecos de un CLOZE, con los puntos llevados de la escala del criterio ({@code total_points}) a
     * la de la pregunta, para que sumen lo mismo que el puntaje que se muestra.
     *
     * @param keyed  la clave y la respuesta con que se puntuo
     * @param points lo que vale la pregunta en el contenido
     * @return un elemento por hueco
     */
    private List<AttemptReviewBlank> blanksOf(final GradingService.KeyedAnswer keyed, final BigDecimal points) {
        final JsonNode total = keyed.criterion().path("total_points");
        final BigDecimal factor = total.isNumber() && total.decimalValue().signum() > 0
                ? points.divide(total.decimalValue(), RATIO_SCALE, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        final JsonNode criterion = RoscoPolicy.forGrading(keyed.version().getType().name(),
                read(keyed.version().getPayload()), keyed.criterion());
        return clozeCorrector.scoreBlanks(criterion, keyed.response()).stream()
                .map(blank -> new AttemptReviewBlank(blank.index(),
                        blank.possible().signum() > 0 && blank.earned().compareTo(blank.possible()) >= 0,
                        blank.earned().multiply(factor).setScale(POINTS_SCALE, RoundingMode.HALF_UP),
                        blank.possible().multiply(factor).setScale(POINTS_SCALE, RoundingMode.HALF_UP)))
                .toList();
    }

    /**
     * El enunciado que vio el alumno: en una calculada, con los valores que le toco en este intento.
     *
     * @param version   la version de la pregunta
     * @param attemptId el intento
     * @return el enunciado
     */
    private String statementOf(final ItemVersionEntity version, final UUID attemptId) {
        if (!version.getType().isCalculated()) {
            return version.getStatement();
        }
        return calculatedDraws.find(attemptId, version.getId())
                .map(CalculatedDrawResult::variableValues)
                .map(values -> StudentContentReader.withValues(version.getStatement(), values))
                .orElse(version.getStatement());
    }

    /**
     * En una calculada agrega el resultado de la formula con el sorteo del intento; en el resto devuelve la clave tal cual.
     *
     * @param criterion la clave, con {@code values} si es calculada
     * @return la clave para el alumno, sin modificar la original
     */
    private JsonNode withExpectedValue(final JsonNode criterion) {
        if (!(criterion.deepCopy() instanceof ObjectNode copy) || !criterion.path("formula").isString()
                || !criterion.path("values").isObject()) {
            return criterion;
        }
        final Map<String, BigDecimal> drawn = criterion.path("values").properties().stream()
                .filter(value -> value.getValue().isNumber())
                .collect(Collectors.toMap(Map.Entry::getKey, value -> value.getValue().decimalValue()));
        try {
            copy.put("expected_value", formulas.result(criterion.path("formula").stringValue(), drawn));
        } catch (IllegalArgumentException notANumber) {
            // Sin resultado calculable la clave sale igual, sin el valor esperado: la revision no falla.
            return copy;
        }
        return copy;
    }

    private JsonNode read(final String json) {
        try {
            return json == null ? null : mapper.readTree(json);
        } catch (JacksonException ex) {
            return null;
        }
    }
}
