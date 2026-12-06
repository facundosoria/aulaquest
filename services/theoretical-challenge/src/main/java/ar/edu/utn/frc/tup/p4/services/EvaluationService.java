package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.configs.ManualCorrectionDeadline;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptCorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptFinalizedResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptResultItem;
import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureAcknowledgementResponse;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureDispatchRequest;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradeRectificationEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.AttemptAccess;
import ar.edu.utn.frc.tup.p4.models.AttemptResultStatus;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.GradingResult;
import ar.edu.utn.frc.tup.p4.models.OnTimeLimit;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeRectificationRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Business logic for the theoretical attempt closure (HU16).
 *
 * <p>The {@link #dispatch(ClosureDispatchRequest)} method is the single entry point.
 * Concurrency idempotency: if two requests arrive concurrently for the same {@code deliveryId},
 * the unique constraint violation is caught, the winner's record is re-read, and 202 is returned.</p>
 *
 * <p>CI-22: records optional attempt number.</p>
 * <p>CI-40: status is {@code FINAL} when closed with answers, {@code NO_ANSWERS} without draft.</p>
 * <p>CI-73: el modo de correccion se decide por intento: {@code DEFERRED} solo si alguna pregunta que
 * recibio el intento necesita al profesor ({@link #needsTeacherReview}). Sin sorteo, el del contenido.</p>
 * <p>D22 (reemplaza CI-75): la evaluacion copia el {@code studentId} del borrador; sin borrador queda null.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.GodClass")
public class EvaluationService {

    /** HU30-CA2: the 404 of an attempt without a grade yet (or of another organization, HU112). */
    public static final String NO_GRADE = "el intento no tiene nota";

    /** Origen del cierre: define si valida el plazo local y si corrige una entrega vacia. */
    private enum ClosureSource {
        /** Despacho externo de HU16, que conserva NO_ANSWERS sin nota. */
        DISPATCH,
        /** Entrega o ultima confirmacion del alumno: valida el plazo despues de bloquear. */
        STUDENT,
        /** Vencimiento del Motor o barrido revalidado, con nota incluso sin respuestas. */
        ENGINE
    }

    /** Repository for evaluation records. */
    private final EvaluationRepository evaluationRepository;

    /** Repository for draft attempt records. */
    private final DraftAttemptRepository draftAttemptRepository;

    /** Repository for composed content records (HU14). */
    private final ContentRepository contentRepository;

    /** Transaction template used to scope atomic writes and cleanly handle concurrency collisions. */
    private final TransactionTemplate transactionTemplate;

    /** ITG-03 / TRX-02: encolado durable; el calculo ocurre fuera del commit del cierre. */
    private final IntegrityEvaluationJobs integrityEvaluationJobs;

    /** Corrige las entregas de contenidos IMMEDIATE (HU32). */
    private final GradingService gradingService;

    /** Bolsa de preguntas: las preguntas que recibio cada intento. */
    private final QuestionDrawService questionDraws;

    /** Guarda el detalle por pregunta de una evaluacion corregida (HU32-CA5). */
    private final EvaluationItemRepository evaluationItemRepository;

    /** Escribe CHALLENGE_CORRECTED en el outbox, dentro de la transaccion del cierre (HU32-CA7). */
    private final CorrectionEventWriter correctionEventWriter;

    /** Encola las preguntas que HU33 dejo PENDING, para que las corrija el profesor (HU36). */
    private final ManualCorrectionService manualCorrectionService;

    /** Reloj en microsegundos: el instante de cierre es el mismo que se guarda y se publica. */
    private final Clock clock;

    /** HU82: hasta cuando se puede corregir una entrega que espera al profesor. */
    private final ManualCorrectionDeadline correctionDeadline;

    /** HU54: la ultima rectificacion explica la nota vigente en las lecturas. */
    private final GradeRectificationRepository rectifications;

    /** Regla unica de la autoridad de la nota (O-6). */
    private final GradeRevisionService revisions;

    /** HU96: el plazo propio del profesor y el paso a la sugerencia de la IA. */
    private final CorrectionHandoffSchedule handoffSchedule;

    /** Refresca el candidato del barrido despues de bloquearlo (INT-03). */
    private final EntityManager entityManager;

    /** HU74: si el alumno ya puede ver el detalle por pregunta de su intento. */
    private final StudentCorrectionPolicy correctionPolicy;

    /** HU74: las lecturas cortas de {@code result} y {@code submit}, separadas por la consulta al Motor. */
    private final ReadOnlyTransactions reads;

    /**
     * Processes a closure dispatch from G09 and returns an acknowledgement.
     *
     * <p>Idempotency is guaranteed across serial and concurrent dispatches:
     * duplicate deliveryIds resolve to the existing evaluation record (HU16-CA2).</p>
     *
     * @param request the closure dispatch payload
     * @return the acknowledgement with the evaluation ID, status and correction indicator
     */
    public ClosureAcknowledgementResponse dispatch(final ClosureDispatchRequest request) {
        // Fast pre-check: if already closed, return without entering transaction.
        final Optional<EvaluationEntity> existing =
                evaluationRepository.findByDeliveryId(request.getDeliveryId());
        if (existing.isPresent()) {
            log.info("[HU16] Idempotent dispatch | deliveryId={} evaluationId={}",
                    request.getDeliveryId(), existing.get().getId());
            return toResponse(existing.get());
        }

        try {
            return transactionTemplate.execute(status -> doDispatch(request));
        } catch (DataIntegrityViolationException ex) {
            // Concurrent race condition: another thread won the insert on unique delivery_id.
            log.info("[HU16] Concurrent dispatch race detected for deliveryId={}, re-reading winner",
                    request.getDeliveryId());
            return evaluationRepository.findByDeliveryId(request.getDeliveryId())
                    .map(this::toResponse)
                    .orElseThrow(() -> ex);
        }
    }

    /**
     * Executes the dispatch logic inside an atomic transaction.
     *
     * @param request the closure dispatch payload
     * @return the response acknowledgement
     */
    private ClosureAcknowledgementResponse doDispatch(final ClosureDispatchRequest request) {
        return toResponse(close(request.getDeliveryId(), request.getContentBinding().getContentId(),
                request.getAttemptNumber(), request.getContentBinding().getVersion(), null, false, ClosureSource.DISPATCH));
    }

    /**
     * HU65 CA3-CA5: el alumno entrega su intento. Congela el borrador, corrige si el
     * contenido es {@code IMMEDIATE} y escribe {@code ATTEMPT_FINALIZED} y, si hubo nota,
     * {@code CHALLENGE_CORRECTED}, todo en una transaccion. Una segunda entrega devuelve
     * lo mismo sin escribir nada.
     *
     * @param studentId el alumno que trae el gateway
     * @param attemptId el intento del motor
     * @return el estado del intento ya entregado
     */
    public AttemptResultResponse submit(final String studentId, final UUID attemptId) {
        final DraftAttemptEntity draft = ownDraft(studentId, attemptId);
        // HU79 CA6: el mago se cierra solo, con la ultima confirmacion (finishSequential).
        if (contentRepository.findQuizModeById(draft.getContentId()).orElse(QuizMode.STANDARD) == QuizMode.WIZARD) {
            throw new TheoryException(TheoryErrorCode.THEORY_ATTEMPT_SEQUENTIAL_ONLY, WizardAttemptErrors.SEQUENTIAL_ONLY);
        }
        final int gradeScale = gradeScaleOf(draft);
        final Optional<EvaluationEntity> existing = evaluationRepository.findByDeliveryId(attemptId);
        if (existing.isPresent()) {
            return submittedResult(draft, existing.get(), gradeScale);
        }
        // HU74: el veredicto del Motor se consulta despues del commit del cierre, nunca dentro de esa transaccion.
        try {
            return submittedResult(draft, transactionTemplate.execute(status -> {
                return closeStudentAttempt(attemptId, draft.getContentId(), null, true, true);
            }), gradeScale);
        } catch (DataIntegrityViolationException ex) {
            log.info("[HU65] Concurrent submit for attemptId={}, re-reading winner", attemptId);
            return evaluationRepository.findByDeliveryId(attemptId)
                    .map(winner -> submittedResult(draft, winner, gradeScale))
                    .orElseThrow(() -> ex);
        }
    }

    /**
     * HU79 CA4: cierra el intento del cuestionario del mago cuando el alumno confirma la ultima
     * pregunta. Es el mismo cierre que la entrega (HU65): congela el borrador, corrige y escribe
     * {@code ATTEMPT_FINALIZED} y {@code CHALLENGE_CORRECTED}.
     *
     * <p>Corre en la transaccion de la confirmacion, que ya tiene bloqueada la fila del intento: la
     * ultima respuesta y el cierre quedan juntos, o no queda ninguno. Si el intento ya estaba cerrado
     * (un doble clic en la ultima pregunta), devuelve la evaluacion que hay sin escribir nada.</p>
     *
     * @param attemptId el intento del motor
     * @param contentId el contenido del intento
     * @return la evaluacion del intento
     */
    @Transactional
    public EvaluationEntity finishSequential(final UUID attemptId, final UUID contentId) {
        return closeStudentAttempt(attemptId, contentId, null, true, true);
    }

    /**
     * HU66 CA2: el motor vencio el intento, sin {@code on_time_limit} ni {@code expired_at}.
     *
     * @param attemptId el intento del motor
     * @return si este llamado lo cerro
     * @see #expire(UUID, OnTimeLimit, Instant)
     */
    public boolean expire(final UUID attemptId) {
        return expire(attemptId, null, null);
    }

    /**
     * HU66 CA2 y HU102: el motor vencio el intento. La accion sale del evento y, si no viene, de la
     * que mando el motor al abrir el intento.
     *
     * <ul>
     *   <li>{@code SUBMIT}: el motor ya entrego. Se congela lo guardado, se corrige con la hora del
     *       vencimiento ({@code expired_at}) y no se publica {@code ATTEMPT_FINALIZED}: el motor la
     *       rechazaria y quedaria reintentandose.</li>
     *   <li>{@code MARK_LATE}: el intento sigue abierto; el alumno puede entregar tarde.</li>
     *   <li>{@code CLOSE}: no hay entrega; el cierre llega con {@code CHALLENGE_ABORTED}.</li>
     *   <li>Sin accion (el motor de antes de HU102): se cierra como una entrega, como siempre.</li>
     * </ul>
     *
     * <p>Si ya estaba entregado, o el intento no es nuestro, no cambia nada.</p>
     *
     * @param attemptId     el intento del motor
     * @param fromEvent     la accion que trae el evento, o {@code null}
     * @param expiredAt     el {@code expired_at} del evento, o {@code null}
     * @return si este llamado lo cerro
     */
    public boolean expire(final UUID attemptId, final OnTimeLimit fromEvent, final Instant expiredAt) {
        final Optional<DraftAttemptEntity> draft = draftAttemptRepository.findByDeliveryId(attemptId);
        if (draft.isEmpty()) {
            log.warn("[HU66] Vencimiento de un intento desconocido, se ignora | attemptId={}", attemptId);
            return false;
        }
        if (evaluationRepository.findByDeliveryId(attemptId).isPresent()) {
            return false;
        }
        final OnTimeLimit action = fromEvent != null ? fromEvent : draft.get().getOnTimeLimit();
        if (action == OnTimeLimit.MARK_LATE || action == OnTimeLimit.CLOSE) {
            log.info("[HU102] Vencimiento con {}: el intento no se cierra aca | attemptId={}", action, attemptId);
            return false;
        }
        final boolean engineSubmitted = action == OnTimeLimit.SUBMIT;
        final Instant closedAt = engineSubmitted ? submissionTime(draft.get(), expiredAt) : null;
        try {
            // Con SUBMIT el motor ya entrego: espera solo la nota (CHALLENGE_CORRECTED), tambien la 0.
            transactionTemplate.execute(status -> closeStudentAttempt(attemptId, draft.get().getContentId(),
                    closedAt, !engineSubmitted, false));
            return true;
        } catch (DataIntegrityViolationException ex) {
            // Sin evaluacion ganadora no fue una carrera: se propaga para que Kafka reintente y no marque procesado.
            evaluationRepository.findByDeliveryId(attemptId).orElseThrow(() -> ex);
            log.info("[HU66] El intento se entrego mientras vencia | attemptId={}", attemptId);
            return false;
        }
    }

    /**
     * INT-03 / HU102: revalida el candidato del barrido bajo el bloqueo que conserva hasta cerrar.
     * El evento del Motor conserva su autoridad y no pasa por esta comprobacion local.
     * @param attemptId candidato seleccionado sin bloqueo
     * @param cutoff ultimo plazo admitido por el margen del barrido
     * @return si se cerro un candidato que sigue vencido
     */
    public boolean expireOverdue(final UUID attemptId, final Instant cutoff) {
        return Boolean.TRUE.equals(transactionTemplate.execute(status -> {
            final Optional<DraftAttemptEntity> locked = draftAttemptRepository.lockByDeliveryId(attemptId);
            if (locked.isEmpty()) {
                return false;
            }
            final DraftAttemptEntity draft = locked.get();
            entityManager.refresh(draft);
            if (draft.isClosed() || draft.isDeleted() || draft.getOnTimeLimit() != OnTimeLimit.SUBMIT
                    || draft.getClosesAt() == null || draft.getClosesAt().isAfter(cutoff)
                    || evaluationRepository.findByDeliveryId(attemptId).isPresent()) {
                return false;
            }
            closeStudentAttempt(attemptId, draft.getContentId(), draft.getClosesAt(), false, false);
            return true;
        }));
    }

    /**
     * HU102: la hora de la entrega que hizo el motor. Manda {@code expired_at}, tal cual y en
     * microsegundos, para que {@code finalized} reporte lo mismo que registro el motor. Sin
     * {@code expired_at} vale el plazo de la apertura; sin ninguno, el reloj.
     *
     * @param draft     el intento
     * @param expiredAt el {@code expired_at} del evento, o {@code null}
     * @return la hora de la entrega, o {@code null} para usar el reloj
     */
    private static Instant submissionTime(final DraftAttemptEntity draft, final Instant expiredAt) {
        if (expiredAt == null) {
            return draft.getClosesAt();
        }
        final Instant micros = expiredAt.truncatedTo(ChronoUnit.MICROS);
        if (draft.getClosesAt() != null && !draft.getClosesAt().equals(micros)) {
            log.warn("[HU102] expired_at distinto del plazo de la apertura, vale el del motor | attemptId={} "
                    + "closesAt={} expiredAt={}", draft.getDeliveryId(), draft.getClosesAt(), micros);
        }
        return micros;
    }

    /**
     * HU82: el motor aviso que vencio el intento porque el profesor no corrigio a tiempo
     * ({@code CHALLENGE_ABORTED} con {@code EXPIRED}). Manda el motor, aunque nuestro vencimiento
     * todavia no haya llegado.
     *
     * <p>Una correccion pendiente vence en ese momento. Una que ya tenia nota final no se borra:
     * la nota le llego tarde al motor, que no la tomo. Queda marcada con {@code engine_expired_at}
     * para que el alumno vea lo mismo que registra el motor, y se loguea como incidente.</p>
     *
     * @param attemptId el intento del motor
     * @return si este aviso cambio algo
     */
    public boolean expireCorrectionByEngine(final UUID attemptId) {
        final Optional<EvaluationEntity> delivered = evaluationRepository.findByDeliveryId(attemptId);
        if (delivered.isEmpty()) {
            log.warn("[HU82] Vencimiento de correccion de un intento sin entrega, se ignora | attemptId={}", attemptId);
            return false;
        }
        return Boolean.TRUE.equals(transactionTemplate.execute(status -> markExpiredByEngine(delivered.get().getId())));
    }

    // Con la evaluacion bloqueada, como el profesor al corregir y el barrido al vencer.
    private boolean markExpiredByEngine(final UUID evaluationId) {
        final EvaluationEntity evaluation = evaluationRepository.lockById(evaluationId).orElse(null);
        if (evaluation == null || evaluation.getEngineExpiredAt() != null
                || EvaluationStatus.NO_ANSWERS.equals(evaluation.getStatus())) {
            return false;
        }
        evaluation.setEngineExpiredAt(clock.instant());
        if (EvaluationStatus.PENDING.equals(evaluation.getStatus())) {
            evaluation.setStatus(EvaluationStatus.EXPIRED);
        } else if (EvaluationStatus.FINAL.equals(evaluation.getStatus())) {
            log.warn("[HU82] Nota no reconocida por el motor: llego despues de que vencio el intento | "
                    + "attemptId={} evaluationId={}", evaluation.getDeliveryId(), evaluationId);
        }
        return true;
    }

    /**
     * HU102: el motor cerro el intento sin entrega porque vencio con {@code on_time_limit} CLOSE
     * ({@code CHALLENGE_ABORTED} con {@code cause = TIME_LIMIT_CLOSE}). Se congela el borrador y el
     * alumno ve {@code CLOSED_BY_ENGINE}; no hay evaluacion ni nota.
     *
     * @param attemptId el intento del motor
     * @return si este aviso cambio algo
     */
    public boolean closeByEngine(final UUID attemptId) {
        return Boolean.TRUE.equals(transactionTemplate.execute(status -> {
            final Optional<DraftAttemptEntity> locked = draftAttemptRepository.lockByDeliveryId(attemptId);
            if (locked.isEmpty()) {
                log.warn("[HU102] Cierre por tiempo de un intento desconocido, se ignora | attemptId={}", attemptId);
                return false;
            }
            if (locked.get().getEngineClosedAt() != null) {
                return false;
            }
            if (evaluationRepository.findByDeliveryId(attemptId).isPresent()) {
                log.warn("[HU102] El motor cerro sin entrega un intento ya entregado aca, se ignora | attemptId={}",
                        attemptId);
                return false;
            }
            locked.get().closeByEngine(clock.instant());
            return true;
        }));
    }

    /**
     * HU102: el motor rechazo la entrega tardia por su {@code late_policy}
     * ({@code CHALLENGE_ABORTED} con {@code cause = LATE_DELIVERY_REJECTED}). La entrega sale de la
     * cola docente si esperaba nota (queda {@code EXPIRED}, como una correccion vencida) y el alumno
     * ve {@code LATE_REJECTED}.
     *
     * @param attemptId el intento del motor
     * @return si este aviso cambio algo
     */
    public boolean rejectLateDelivery(final UUID attemptId) {
        final Optional<EvaluationEntity> delivered = evaluationRepository.findByDeliveryId(attemptId);
        if (delivered.isEmpty()) {
            log.warn("[HU102] Rechazo de una entrega tardia que no tenemos, se ignora | attemptId={}", attemptId);
            return false;
        }
        return Boolean.TRUE.equals(transactionTemplate.execute(status -> {
            final EvaluationEntity evaluation = evaluationRepository.lockById(delivered.get().getId()).orElse(null);
            if (evaluation == null || evaluation.getEngineRejectedAt() != null) {
                return false;
            }
            evaluation.setEngineRejectedAt(clock.instant());
            if (EvaluationStatus.PENDING.equals(evaluation.getStatus())) {
                evaluation.setStatus(EvaluationStatus.EXPIRED);
            }
            return true;
        }));
    }

    /**
     * HU65/HU62: el alumno consulta su intento; la nota aparece recien cuando se entrego. HU74: la consulta al Motor
     * corre fuera de toda transaccion, entre dos lecturas cortas, para no retener una conexion de la base.
     *
     * @param studentId el alumno que trae el gateway
     * @param attemptId el intento del motor
     * @return el estado del intento
     */
    public AttemptResultResponse result(final String studentId, final UUID attemptId) {
        final ResultRead read = reads.execute(tx -> {
            final DraftAttemptEntity draft = ownDraft(studentId, attemptId);
            final int gradeScale = gradeScaleOf(draft);
            return evaluationRepository.findByDeliveryId(attemptId)
                    .map(evaluation -> new ResultRead(draft, gradeScale, evaluation, null))
                    .orElseGet(() -> new ResultRead(draft, gradeScale, null,
                            openResult(attemptId, draft, gradeScale)));
        });
        if (read.open() != null) {
            return read.open();
        }
        return submittedResult(read.draft(), read.evaluation(), read.gradeScale());
    }

    /**
     * Lo que lee {@code result} antes de preguntarle al Motor.
     *
     * @param draft      el intento del alumno
     * @param gradeScale la escala de su contenido
     * @param evaluation su evaluacion, o null si no se entrego
     * @param open       el resultado ya armado de un intento sin entregar, o null
     */
    private record ResultRead(DraftAttemptEntity draft, int gradeScale, EvaluationEntity evaluation,
                              AttemptResultResponse open) {
    }

    /**
     * HU71: la escala en la que el alumno lee el resultado. Viaja en todos los estados,
     * tambien con el intento abierto, para que el front la conozca antes de que haya nota.
     * El borrador siempre tiene contenido (fk_draft_attempt_content): si no lo tiene, los
     * datos estan rotos y la lectura falla en vez de adivinar una escala.
     *
     * @param draft el intento
     * @return la escala de su contenido
     */
    private int gradeScaleOf(final DraftAttemptEntity draft) {
        return contentRepository.findGradeScaleById(draft.getContentId())
                .orElseThrow(() -> new IllegalStateException(
                        "el intento " + draft.getDeliveryId() + " apunta a un contenido que no existe"));
    }

    // El resultado de un intento que todavia no se entrego: abierto, o con el plazo ya vencido
    // (el alumno todavia puede entregar; ver AttemptResultStatus.DEADLINE_PASSED).
    private AttemptResultResponse openResult(final UUID attemptId, final DraftAttemptEntity draft,
                                             final int gradeScale) {
        final boolean expired = draft.getClosesAt() != null && !clock.instant().isBefore(draft.getClosesAt());
        final AttemptResultStatus status = draft.getEngineClosedAt() != null ? AttemptResultStatus.CLOSED_BY_ENGINE
                : expired ? AttemptResultStatus.DEADLINE_PASSED : AttemptResultStatus.OPEN;
        return new AttemptResultResponse(attemptId, status, false, null, null, null, List.of(), gradeScale, null, false);
    }

    // UNDER_REVIEW nunca muestra una nota consolidada, y en NO_ANSWERS el cero interno del motor no se muestra.
    // HU74: el detalle por pregunta sale solo con la correccion liberada (StudentCorrectionPolicy): si el Motor
    // no la libera, o no respondio, items viaja vacio. En una verdadero/falso, ver que saco 0 ya diria cual era
    // la respuesta correcta. La nota general no cambia.
    private AttemptResultResponse submittedResult(final DraftAttemptEntity draft, final EvaluationEntity evaluation,
                                                  final int gradeScale) {
        final UUID attemptId = draft.getDeliveryId();
        final AttemptResultStatus status = AttemptResultStatus.fromEvaluation(evaluation.getStatus(), evaluation.getGrade(),
                evaluation.getEngineExpiredAt(), evaluation.getEngineRejectedAt());
        final boolean graded = status == AttemptResultStatus.GRADED;
        // La consulta al Motor va sola, fuera de la transaccion; las lecturas de la base, despues, en una corta.
        final boolean released = correctionPolicy.correctionVisibleForContent(status, draft.getContentId(),
                attemptId);
        return reads.execute(tx -> {
            final List<AttemptResultItem> items = released
                    ? evaluationItemRepository.findResultItems(evaluation.getId())
                    : List.of();
            // HU54: la fecha de rectificacion acompana a la nota; sin nota visible no se revela que cambio.
            final Instant rectifiedAt = graded ? rectificationOf(evaluation)
                    .map(GradeRectificationEntity::getRectifiedAt).orElse(null) : null;
            // La regla es una sola, la de GradeRevisionService, y solo se informa con la nota visible.
            final boolean manuallyAdjusted = graded && revisions.isManuallyAdjusted(evaluation);
            return new AttemptResultResponse(attemptId, status, true, evaluation.getCorrection(),
                    graded ? evaluation.getGrade() : null, evaluation.getClosedAt(), items, gradeScale, rectifiedAt,
                    manuallyAdjusted);
        });
    }

    /**
     * HU68 CA2: lectura de respaldo del motor. Tambien dice si la entrega espera a un profesor, para que el
     * motor no la venza como una correccion automatica que no respondio.
     *
     * @param attemptId el intento del motor
     * @return si se entrego, cuando y si espera correccion manual
     */
    public AttemptFinalizedResponse finalized(final UUID attemptId) {
        final Optional<EvaluationEntity> evaluation = evaluationOfExisting(attemptId);
        return new AttemptFinalizedResponse(attemptId, evaluation.isPresent(),
                evaluation.map(EvaluationEntity::getClosedAt).orElse(null),
                evaluation.map(EvaluationEntity::awaitsManualCorrection).orElse(false));
    }

    /**
     * HU68: respaldo del motor si se perdio {@code CHALLENGE_CORRECTED}. Mientras no hay nota
     * (intento abierto, o diferido esperando al profesor) es 404, como en el G05: el motor
     * lo lee como "todavia nada" y vuelve a preguntar.
     *
     * @param attemptId el intento del motor
     * <p>HU54: la nota y su ultima rectificacion se leen en la misma transaccion. Las dos se confirman
     * juntas, asi que nunca se mezcla una nota con los datos de otra revision.</p>
     *
     * @return la nota, con el mismo status que el evento y su revision vigente
     */
    @Transactional(readOnly = true)
    public AttemptCorrectionResponse correction(final UUID attemptId) {
        return evaluationOfExisting(attemptId)
                // HU82: una correccion vencida tampoco tiene nota; el motor vence el intento con este 404.
                // HU102: una entrega tardia que el motor rechazo tampoco, aunque se haya corregido antes
                // del rechazo; la nota queda guardada pero no se vuelve a ofrecer.
                .filter(EvaluationEntity::hasRecoverableGrade)
                .map(evaluation -> correctionOf(attemptId, evaluation))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, NO_GRADE));
    }

    // Issue #189: las lecturas del motor separan "el intento no existe aca" (THEORY_ATTEMPT_NOT_FOUND) de
    // "existe pero todavia no se entrego o no tiene nota", para que el motor pueda cerrarlo y liberar la vida.
    private Optional<EvaluationEntity> evaluationOfExisting(final UUID attemptId) {
        final Optional<EvaluationEntity> evaluation = evaluationRepository.findByDeliveryId(attemptId);
        if (evaluation.isEmpty() && draftAttemptRepository.findByDeliveryId(attemptId).isEmpty()) {
            throw new AttemptNotFoundException();
        }
        return evaluation;
    }

    private AttemptCorrectionResponse correctionOf(final UUID attemptId, final EvaluationEntity evaluation) {
        final Optional<GradeRectificationEntity> rectification = rectificationOf(evaluation);
        return new AttemptCorrectionResponse(attemptId, CorrectionEventWriter.STATUS_COMPLETED, evaluation.getGrade(),
                evaluation.getGradeRevision(), rectification.map(GradeRectificationEntity::getId).orElse(null),
                rectification.map(GradeRectificationEntity::getRectifiedAt).orElse(null),
                rectification.map(GradeRectificationEntity::getReason).orElse(null),
                rectification.map(GradeRectificationEntity::getActorId).orElse(null));
    }

    // El asiento de la revision leida, no el ultimo: nota y asiento salen de la misma revision.
    // La revision 1 es la primera nota y no tiene asiento.
    private Optional<GradeRectificationEntity> rectificationOf(final EvaluationEntity evaluation) {
        return evaluation.getGradeRevision() > 1
                ? rectifications.findByEvaluationIdAndGradeRevision(evaluation.getId(), evaluation.getGradeRevision())
                : Optional.empty();
    }

    /**
     * HU113: cierra el intento de un alumno como {@link #close} y, en la misma transaccion, calcula las
     * alertas de integridad con lo que mando el navegador. Las alertas no tocan la nota ni el evento.
     *
     * @param attemptId el intento del motor
     * @param contentId el contenido del intento
     * @param closedAt el instante de cierre informado por el motor, o {@code null} para usar el reloj
     * @param announce si escribe {@code ATTEMPT_FINALIZED}
     * @param studentSubmission si debe validar el plazo de la entrega del alumno
     * @return la evaluacion del intento
     */
    private EvaluationEntity closeStudentAttempt(final UUID attemptId, final UUID contentId, final Instant closedAt,
                                                 final boolean announce, final boolean studentSubmission) {
        return close(attemptId, contentId, null, null, closedAt, announce,
                studentSubmission ? ClosureSource.STUDENT : ClosureSource.ENGINE);
    }

    /**
     * Cierra un intento: el despacho del G09 (HU16), la entrega del alumno (HU65) y el
     * vencimiento (HU66) comparten el congelado y la correccion.
     *
     * @param attemptId      el intento
     * @param contentId      el contenido del intento
     * @param attemptNumber  el numero de intento que manda el despacho, si viene
     * @param contentVersion la version que manda el despacho, si viene
     * @param closedAt       HU102: la hora de la entrega si la puso el motor, o {@code null} para el reloj
     * @param announce       si escribe {@code ATTEMPT_FINALIZED}: solo cuando cerramos nosotros
     * @param source         origen del cierre, para la validacion del plazo y la nota de una entrega vacia
     * @return la evaluacion guardada
     */
    private EvaluationEntity close(final UUID attemptId, final UUID contentId, final Integer attemptNumber,
                                   final Integer contentVersion, final Instant closedAt, final boolean announce,
                                   final ClosureSource source) {
        // Se bloquea la fila del intento, la misma que bloquea el guardado del borrador (HU47): una
        // entrega y un autoguardado del mismo intento no se pisan, y los intentos de otros alumnos no
        // esperan. Sin borrador (el despacho de HU16), la carrera la corta el delivery_id unico.
        final Optional<DraftAttemptEntity> draftOpt = draftAttemptRepository.lockByDeliveryId(attemptId);
        // HU53: el registro de una edicion espera al cierre y lo incluye, o el cierre espera
        // y corrige con la clave nueva. El worker nunca mantiene este bloqueo.
        final ContentEntity content = contentRepository.lockForGrading(contentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe el contenido"));
        // Con el intento ya bloqueado: si otro cierre gano, se devuelve el suyo.
        final Optional<EvaluationEntity> existing = evaluationRepository.findByDeliveryId(attemptId);
        if (existing.isPresent()) {
            return existing.get();
        }

        // Verify draft contentId matches binding if draft exists
        if (draftOpt.isPresent() && !draftOpt.get().getContentId().equals(content.getId())) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "el borrador es de otro contenido que el del despacho");
        }

        final Instant now = clock.instant();
        if (source == ClosureSource.STUDENT && draftOpt.isPresent()) {
            requireSubmittable(draftOpt.get(), attemptId, now);
        }
        final EvaluationEntity evaluation = buildEvaluation(attemptId, attemptNumber, contentVersion, content,
                draftOpt.orElse(null), closedAt, now);
        // HU82: la entrega que espera al profesor vence con el plazo del motor, contado desde el
        // mismo instante que le llega como submittedAt.
        if (EvaluationStatus.PENDING.equals(evaluation.getStatus())) {
            // Un intento abierto antes de que Engine mandara el plazo no lo tiene guardado: se lo vence con las horas
            // con las que Engine lo cerraba entonces, para que la entrega no falle al cerrar.
            final Integer engineHours = draftOpt.map(DraftAttemptEntity::getCorrectionDeadlineHours)
                    .orElse(ManualCorrectionDeadline.LEGACY_HOURS);
            evaluation.setCorrectionDueAt(correctionDeadline.dueAt(evaluation.getClosedAt(), engineHours));
            handoffSchedule.apply(evaluation, engineHours);
        }
        final Optional<GradingResult> result = gradeOnClosure(content, evaluation, source != ClosureSource.DISPATCH);
        result.ifPresent(graded -> evaluation.setGrade(graded.grade()));
        evaluationRepository.saveAndFlush(evaluation);
        if (announce) {
            correctionEventWriter.writeAttemptFinalized(evaluation);
        }
        result.ifPresent(graded -> recordGrading(evaluation, graded));
        manualCorrectionService.enqueue(evaluation);
        manualCorrectionService.registerSettledShortAnswers(evaluation);
        if (source != ClosureSource.DISPATCH) {
            integrityEvaluationJobs.enqueue(attemptId, evaluation.getId(), content.getOrganizationId());
        }

        log.info("[HU16] Closure accepted | deliveryId={} evaluationId={} graded={}",
                attemptId, evaluation.getId(), result.isPresent());
        return evaluation;
    }

    /**
     * HU102: despues del plazo solo entrega el alumno con MARK_LATE. Con SUBMIT entrega el motor, con
     * la hora exacta del plazo, y con CLOSE no hay entrega: una entrega del alumno con otra hora el
     * motor la rechaza y el evento queda reintentandose. Corre con la fila bloqueada y el instante se
     * toma despues del bloqueo (H-23), el mismo que queda como hora de la entrega. Si otro cierre gano
     * mientras se esperaba el bloqueo, no rechaza: {@code close} devuelve ese cierre.
     *
     * @param draft el borrador bloqueado
     * @param attemptId el intento
     * @param at instante posterior a los bloqueos, que se persistira y publicara
     * @throws TheoryException 409 {@code THEORY_ATTEMPT_DEADLINE_PASSED}
     */
    private void requireSubmittable(final DraftAttemptEntity draft, final UUID attemptId, final Instant at) {
        // HU102: el motor ya cerro el intento sin entrega (CLOSE); no hay entrega posible.
        if (draft.getEngineClosedAt() != null) {
            throw new TheoryException(TheoryErrorCode.THEORY_ATTEMPT_DEADLINE_PASSED, AttemptDeadline.CLOSED_BY_ENGINE);
        }
        AttemptDeadline.requireSubmittable(new AttemptAccess(draft.getStudentId(), draft.getContentId(), attemptId,
                draft.getClosesAt(), draft.getOnTimeLimit()), at);
    }

    private DraftAttemptEntity ownDraft(final String studentId, final UUID attemptId) {
        final DraftAttemptEntity draft = draftAttemptRepository.findByDeliveryId(attemptId)
                .orElseThrow(AttemptNotFoundException::new);
        if (!studentId.equals(draft.getStudentId())) {
            throw new OwnershipDeniedException("el intento no pertenece al alumno");
        }
        return draft;
    }


    /**
     * HU33: corrige las objetivas y deja las abiertas pendientes, con nota null.
     * HU33-CA4: una entrega o vencimiento diferido sin respuestas recibe cero, sin cola docente.
     * El despacho de HU16 sin respuestas conserva su acuse NO_ANSWERS.
     *
     * @param content    el contenido, con sus preguntas
     * @param evaluation la evaluacion todavia sin guardar
     * @param ownClosure si cerramos nosotros (entrega o vencimiento) y no el despacho de HU16
     * @return el resultado, o vacio si esta entrega no se autocorrige
     */
    private Optional<GradingResult> gradeOnClosure(final ContentEntity content, final EvaluationEntity evaluation,
                                                     final boolean ownClosure) {
        if (EvaluationStatus.FINAL.equals(evaluation.getStatus()) || EvaluationStatus.PENDING.equals(evaluation.getStatus())) {
            return Optional.of(gradingService.grade(content, questionDraws.questionsForClosure(evaluation.getDeliveryId(), content),
                    evaluation.getAnswersSnapshot(), evaluation.getDeliveryId()));
        }
        // HU65/HU66: cuando cerramos nosotros, el motor espera la nota igual; sin respuestas es 0.
        if (!ownClosure) {
            return Optional.empty();
        }
        if (needsTeacherReview(evaluation.getDeliveryId(), content)) {
            return Optional.of(new GradingResult(new BigDecimal("0.00"), List.of()));
        }
        return Optional.of(gradingService.grade(content, questionDraws.questionsForClosure(evaluation.getDeliveryId(), content),
                "[]", evaluation.getDeliveryId()));
    }

    /**
     * Guarda el detalle por pregunta y la fila de {@code CHALLENGE_CORRECTED}, en la misma
     * transaccion que la evaluacion (HU32-CA5, CA7): si algo falla, no queda nada.
     *
     * @param evaluation la evaluacion ya guardada, con su id
     * @param result     el resultado de la correccion
     */
    private void recordGrading(final EvaluationEntity evaluation, final GradingResult result) {
        evaluationItemRepository.saveAll(result.items().stream()
                .map(score -> new EvaluationItemEntity(evaluation.getId(), score.contentItemId(),
                        score.assigned(), score.obtained()))
                .toList());
        if (result.grade() != null && !EvaluationStatus.PENDING.equals(evaluation.getStatus())) {
            correctionEventWriter.write(evaluation);
        }
    }

    /**
     * Builds the evaluation entity from the request, content and the optional draft.
     *
     * @param attemptId      the attempt (the dispatch deliveryId)
     * @param attemptNumber  optional attempt number from the dispatch
     * @param contentVersion optional content version from the dispatch
     * @param content the composed content entity from HU14
     * @param draft   the draft, or {@code null} when none exists (HU16-CA5)
     * @param submittedAt HU102: la hora de la entrega del motor, o {@code null} para usar el reloj
     * @param now instante unico tomado despues de los bloqueos
     * @return the unsaved evaluation entity
     */
    private EvaluationEntity buildEvaluation(final UUID attemptId, final Integer attemptNumber,
                                             final Integer contentVersion, final ContentEntity content,
                                             final DraftAttemptEntity draft, final Instant submittedAt, final Instant now) {
        final Instant closed = submittedAt != null ? submittedAt : now;
        final String contentMode = content.getCorrection().name();

        if (draft != null) {
            // El borrador queda congelado en la misma transaccion que la evaluacion.
            draft.close();
            final boolean answered = hasSavedAnswers(draft.getAnswers());
            // Sin respuestas, el acuse NO_ANSWERS conserva el modo del contenido, como antes.
            final boolean review = answered && needsTeacherReview(attemptId, content);
            final String correctionMode = !answered ? contentMode
                    : review ? CorrectionMode.DEFERRED.name() : CorrectionMode.IMMEDIATE.name();

            return EvaluationEntity.builder()
                    .deliveryId(attemptId)
                    .studentId(draft.getStudentId())
                    .attemptNumber(attemptNumber)
                    .contentId(content.getId())
                    .contentVersion(contentVersion)
                    .answersSnapshot(draft.getAnswers())
                    .status(!answered ? EvaluationStatus.NO_ANSWERS
                            : review ? EvaluationStatus.PENDING : EvaluationStatus.FINAL)
                    .correction(correctionMode)
                    .createdAt(now)
                    .closedAt(closed)
                    .build();
        }

        // No draft: close empty, do NOT enqueue for human review (HU16-CA5, CI-40).
        return EvaluationEntity.builder()
                .deliveryId(attemptId)
                .attemptNumber(attemptNumber)
                .contentId(content.getId())
                .contentVersion(contentVersion)
                .status(EvaluationStatus.NO_ANSWERS)
                .correction(contentMode)
                .createdAt(now)
                .closedAt(closed)
                .build();
    }

    /**
     * CI-73 por intento: el intento requiere al profesor si alguna pregunta que recibio requiere revision
     * docente. Mira la version vista y el mismo sorteo que usa {@link GradingService#grade}, asi la nota y el
     * modo no se contradicen.
     *
     * <p>Sin sorteo guardado (un intento que nunca abrio o un contenido con reglas sin sorteo) no se sortea
     * aca: se mantiene el modo del contenido, como antes de la bolsa con abiertas.</p>
     *
     * @param deliveryId el intento
     * @param content    el contenido del intento
     * @return si el intento queda esperando la correccion del profesor
     */
    private boolean needsTeacherReview(final UUID deliveryId, final ContentEntity content) {
        return questionDraws.questionsIfDrawn(deliveryId, content)
                .map(questions -> questions.stream()
                        .anyMatch(question -> question.getItemVersion().getType().needsTeacherReview()))
                .orElseGet(() -> content.getCorrection() == CorrectionMode.DEFERRED);
    }

    /**
     * Maps an evaluation entity to the HTTP response DTO.
     *
     * @param entity the persisted evaluation
     * @return the acknowledgement DTO
     */
    private ClosureAcknowledgementResponse toResponse(final EvaluationEntity entity) {
        return ClosureAcknowledgementResponse.builder()
                .evaluationId(entity.getId())
                .status(EvaluationStatus.PENDING.equals(entity.getStatus()) || EvaluationStatus.EXPIRED.equals(entity.getStatus())
                        ? EvaluationStatus.FINAL : entity.getStatus())
                .correction(entity.getCorrection())
                .build();
    }

    /**
     * Distingue un borrador con respuestas de un autoguardado vacio, ya validado al guardarse.
     * @param answers el arreglo JSON persistido, o null si nunca se guardo
     * @return si hay al menos una entrada en el arreglo
     */
    private static boolean hasSavedAnswers(final String answers) {
        return answers != null && !answers.isBlank() && !answers.matches("\\s*\\[\\s*]\\s*");
    }

}
