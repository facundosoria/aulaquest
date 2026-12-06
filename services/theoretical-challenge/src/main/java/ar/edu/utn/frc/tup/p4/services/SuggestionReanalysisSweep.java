package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CorrectionSuggestionSettings;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionResponse;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.AiOutcome;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ReanalysisStatus;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.SuggestionSource;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Re-analisis de la sugerencia - El barrido que manda al Tema 07 los re-analisis que pidieron los profesores
 * ({@link SuggestionReanalysisService#request}) y guarda el resultado.
 *
 * <p>Corre en la misma vuelta que la sugerencia de la HU91 ({@link CorrectionSuggestionScheduler}): reclama cada
 * pedido, llama al Tema 07 fuera de toda transaccion con la clave {@link SuggestionIdempotencyKey#ofReanalysis} y
 * guarda con la evaluacion bloqueada. Solo un resultado con {@code ai_outcome = APPLIED} reemplaza la sugerencia;
 * cualquier otro es un fallo y la anterior queda. Review PR #209: tambien descarta los pedidos cuya respuesta dejo de
 * esperar, para que ninguno quede en {@code REQUESTED} para siempre. El log nunca lleva la aclaracion del profesor, el
 * enunciado ni la respuesta.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SuggestionReanalysisSweep {

    /** Metrica de los re-analisis terminados; en Prometheus, {@code teoricos_llm_reanalyses_total}. */
    public static final String RESULTS_METRIC = "teoricos.llm.reanalyses";

    /** La etiqueta de {@link #RESULTS_METRIC} con como termino cada intento. */
    public static final String RESULT_TAG = "result";

    /** El resultado de {@link #RESULTS_METRIC} de un re-analisis cuya respuesta dejo de esperar. */
    private static final String DISCARDED = "discarded";

    /** El nombre del span de cada pedido de re-analisis al Tema 07. */
    static final String REANALYSIS_OBSERVATION = "teoricos.llm.reanalysis";

    /** La cola, con la sugerencia y el re-analisis de cada respuesta. */
    private final ManualCorrectionRepository corrections;

    /** El detalle por pregunta, para ver si ya tiene nota. */
    private final EvaluationItemRepository evaluationItems;

    /** Las evaluaciones, que se bloquean antes de guardar. */
    private final EvaluationRepository evaluations;

    /** El corrector de preguntas abiertas del Tema 07. */
    private final LlmCorrectionPort llm;

    /** El lote del barrido y cuanto se reintenta. */
    private final CorrectionSuggestionSettings settings;

    /** Una transaccion para leer y otra para guardar: la llamada al Tema 07 queda afuera. */
    private final TransactionTemplate transactions;

    /** Para leer el snapshot y la rubrica, y armar el detalle de la sugerencia. */
    private final JsonMapper mapper;

    /** El instante de cada paso (CI-76). */
    private final Clock clock;

    /** Cuenta como termina cada intento. */
    private final MeterRegistry meters;

    /** Abre un span por pedido, para que el cliente HTTP propague el {@code traceparent}. */
    private final ObservationRegistry observations;

    /** Las organizaciones cuyo trabajo se barre por separado. */
    private final TenantJobOrganizations organizations;

    /**
     * Una vuelta del barrido: primero descarta los re-analisis de respuestas que dejaron de esperar sin pasar por
     * {@link #save} (nota, vencimiento o traspaso antes de la llamada o entre reintentos), y despues pide un lote de
     * los que siguen en curso. Lo que no entra queda para la proxima vuelta, y uno que falla no frena al resto.
     *
     * @return cuantos re-analisis reemplazaron la sugerencia en esta vuelta
     */
    public int requestAwaiting() {
        final Instant now = clock.instant();
        int completed = 0;
        for (final UUID organizationId : organizations.findAll()) {
            discardStale(organizationId, now);
            final List<UUID> awaiting = corrections.findAwaitingReanalysis(organizationId,
                    ReanalysisStatus.REQUESTED, now, now.minus(settings.retryDelay()),
                    PageRequest.of(0, settings.sweepBatchSize()));
            for (final UUID id : awaiting) {
                try {
                    if (reanalyze(id)) {
                        completed++;
                    }
                } catch (RuntimeException ex) {
                    log.error("[REANALISIS] No se pudo pedir o guardar el re-analisis | correctionId={}", id, ex);
                    recordFailedAttempt(id);
                }
            }
        }
        return completed;
    }

    /**
     * Review PR #209 - Un re-analisis cuya respuesta dejo de esperar fuera de la llamada al Tema 07 ya no lo toma el
     * barrido (la consulta lo excluye) y quedaria en {@code REQUESTED} para siempre. Se descarta en bloque, con el
     * mismo criterio que {@link #save}; si falla, la proxima vuelta lo reintenta sin frenar los pedidos.
     *
     * @param organizationId la organizacion del barrido
     * @param now            el instante de la vuelta
     */
    private void discardStale(final UUID organizationId, final Instant now) {
        try {
            final Integer discarded = transactions.execute(status -> corrections.discardStaleReanalyses(
                    organizationId, ReanalysisStatus.REQUESTED, now));
            if (discarded != null && discarded > 0) {
                meters.counter(RESULTS_METRIC, RESULT_TAG, DISCARDED).increment(discarded);
                log.info("[REANALISIS] Re-analisis de respuestas que ya no esperan: se descartan | cantidad={}",
                        discarded);
            }
        } catch (RuntimeException ex) {
            log.error("[REANALISIS] No se pudieron descartar los re-analisis vencidos | organizationId={}",
                    organizationId, ex);
        }
    }

    /**
     * Pide y guarda un re-analisis, dentro de su propia observacion.
     *
     * @param correctionId la respuesta de la cola
     * @return {@code true} si el re-analisis reemplazo la sugerencia
     */
    public boolean reanalyze(final UUID correctionId) {
        return Observation.createNotStarted(REANALYSIS_OBSERVATION, observations)
                .observe(() -> reanalyzeOnce(correctionId));
    }

    /**
     * Lo que se lee antes de llamar al Tema 07.
     *
     * @param source  la pregunta y la respuesta, sin datos del alumno
     * @param number  el numero de re-analisis, que da la clave
     * @param context la aclaracion del profesor, o {@code null}
     */
    private record Pending(SuggestionSource source, int number, String context) {
    }

    private boolean reanalyzeOnce(final UUID correctionId) {
        final Optional<Pending> found = transactions.execute(status -> {
            final Instant now = clock.instant();
            final Optional<SuggestionSource> source = corrections.findReanalysisSource(
                    correctionId, ReanalysisStatus.REQUESTED, now);
            if (source.isEmpty() || corrections.claimReanalysis(correctionId, ReanalysisStatus.REQUESTED,
                    now, now.minus(settings.retryDelay())) == 0) {
                return Optional.empty();
            }
            return corrections.findById(correctionId).map(correction -> new Pending(source.get(),
                    correction.getReanalysisSequence(), correction.getReanalysisContext()));
        });
        if (found == null || found.isEmpty()) {
            return false;
        }
        final Pending pending = found.get();
        final SuggestionSource source = pending.source();
        final String answer = OpenAnswerTexts.answerText(
                OpenAnswerTexts.responsesByVersion(mapper, source.answersSnapshot()).get(source.itemVersionId()));
        final LlmCorrectionPort.Outcome outcome;
        if (answer == null || answer.isBlank()) {
            // El Tema 07 la rechazaria con 400: no hay nada que re-analizar.
            outcome = new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.BLANK_ANSWER);
        } else {
            final UUID routeCohort = source.courseCohortId() != null
                    ? source.courseCohortId() : source.itemCourseCohortId();
            final ManualCorrectionRepository.CorrectorInputs inputs = corrections
                    .findCorrectorInputs(source.evaluationItemId()).orElse(TeacherCorrectorInputs.NONE);
            outcome = llm.suggest(source.organizationId(), routeCohort, TeacherCorrectorInputs.apply(mapper,
                            OpenAnswerCorrectionBody.of(mapper, source, answer).withTeacherContext(pending.context()),
                            inputs),
                    SuggestionIdempotencyKey.ofReanalysis(source.evaluationItemId(), pending.number(), inputs.revision()));
        }
        return Boolean.TRUE.equals(transactions.execute(status -> save(source, outcome)));
    }

    // Con la evaluacion bloqueada se vuelve a mirar: el profesor, el barrido de HU82 o el traspaso de la HU96
    // pudieron decidir entre la lectura y la respuesta del Tema 07.
    private boolean save(final SuggestionSource source, final LlmCorrectionPort.Outcome outcome) {
        final Instant now = clock.instant();
        final EvaluationEntity evaluation = evaluations.lockById(source.evaluationId()).orElse(null);
        final ManualCorrectionEntity correction = corrections.findById(source.id()).orElse(null);
        if (correction == null || !correction.isReanalysisInProgress()) {
            return false;
        }
        if (evaluation == null || !stillAwaiting(evaluation, correction, now)) {
            discard(correction);
            return false;
        }
        return switch (outcome) {
            case LlmCorrectionPort.Suggested suggested -> applyOrFail(correction, suggested.correction(), now);
            case LlmCorrectionPort.AiUnavailable ignored -> waitOrFail(correction, now, "ai_unavailable");
            case LlmCorrectionPort.InProgress ignored -> waitOrFail(correction, now, "in_progress");
            case LlmCorrectionPort.Unavailable unavailable -> {
                if (unavailable.failure().retryable()) {
                    yield waitOrFail(correction, now, unavailable.failure().tag());
                }
                fail(correction, unavailable.failure().tag());
                yield false;
            }
        };
    }

    // Solo un resultado en que la IA corrigio de verdad reemplaza la sugerencia. Cualquier otro es definitivo
    // para esta clave (el Tema 07 lo repetiria igual), asi que falla al toque y la sugerencia anterior queda.
    // NOT_APPLIED no es una falla: termina en su propio estado (avisos de IA) y es el unico que se devuelve al
    // tope (contrato comun, 2026-11-10); la secuencia de la clave no baja. Un UNAVAILABLE no llega aca
    // (LlmCorrectionClient lo convierte en AiUnavailable), pero si llegara, o si falta ai_outcome, descuenta
    // como cualquier falla (review PR #217): asi ningun camino deja pedir sin tope.
    private boolean applyOrFail(final ManualCorrectionEntity correction, final OpenAnswerCorrectionResponse answer,
                                final Instant now) {
        final AiOutcome outcome = AiOutcome.of(answer.aiOutcome());
        if (outcome == AiOutcome.NOT_APPLIED) {
            correction.failReanalysisWithoutCharge();
            count("not_applied");
            log.info("[REANALISIS] El Tema 07 no aplico IA: queda la sugerencia anterior y no descuenta del tope "
                    + "| correctionId={}", correction.getId());
            return false;
        }
        if (outcome != AiOutcome.APPLIED) {
            fail(correction, "no_ai_result");
            return false;
        }
        correction.completeReanalysis(Boolean.TRUE.equals(answer.correct()), answer.reviewReason(),
                Boolean.TRUE.equals(answer.suspectAnswer()), SuggestionDetailWriter.toJson(mapper, answer), now);
        count("completed");
        log.info("[REANALISIS] Re-analisis guardado | correctionId={} reviewReason={}", correction.getId(),
                answer.reviewReason());
        return true;
    }

    private boolean waitOrFail(final ManualCorrectionEntity correction, final Instant now, final String why) {
        correction.recordReanalysisAttempt(now);
        if (correction.reanalysisGaveUpAt(now, settings.giveUpAfter())) {
            fail(correction, why);
        } else {
            count("retry");
        }
        return false;
    }

    private void fail(final ManualCorrectionEntity correction, final String why) {
        correction.failReanalysis();
        count("failed");
        log.info("[REANALISIS] El re-analisis fallo: queda la sugerencia anterior | correctionId={} motivo={}",
                correction.getId(), why);
    }

    private void discard(final ManualCorrectionEntity correction) {
        correction.discardReanalysis();
        count(DISCARDED);
        log.info("[REANALISIS] La respuesta ya no espera el re-analisis: se descarta | correctionId={}",
                correction.getId());
    }

    /**
     * Una falla al pedir o al guardar no deja el re-analisis primero en cada vuelta: se registra el intento y,
     * pasado {@code give-up-after} desde el pedido, falla. Review PR #209: con la evaluacion bloqueada y el mismo
     * chequeo que {@link #save}, asi una respuesta que dejo de esperar se descarta en lugar de registrar el intento.
     *
     * @param correctionId la respuesta que fallo
     */
    private void recordFailedAttempt(final UUID correctionId) {
        try {
            transactions.executeWithoutResult(status -> corrections.findTarget(correctionId)
                    .flatMap(target -> evaluations.lockById(target.evaluationId()))
                    .ifPresent(evaluation -> corrections.findById(correctionId)
                            .filter(ManualCorrectionEntity::isReanalysisInProgress)
                            .ifPresent(correction -> {
                                final Instant now = clock.instant();
                                if (stillAwaiting(evaluation, correction, now)) {
                                    waitOrFail(correction, now, "error");
                                } else {
                                    discard(correction);
                                }
                            })));
        } catch (RuntimeException ex) {
            log.error("[REANALISIS] No se pudo registrar el intento fallido | correctionId={}", correctionId, ex);
        }
    }

    // Review PR #209: el mismo corte que el pedido (deadlinePassed, con finalize_at de la HU96) y que la consulta del
    // barrido, asi una respuesta que el pedido rechazaria tampoco se guarda.
    private boolean stillAwaiting(final EvaluationEntity evaluation, final ManualCorrectionEntity correction,
                                  final Instant now) {
        if (correction.getHandedToAiAt() != null || !EvaluationStatus.PENDING.equals(evaluation.getStatus())
                || SuggestionReanalysisService.deadlinePassed(evaluation, now)) {
            return false;
        }
        return evaluationItems.findById(correction.getEvaluationItemId())
                .map(item -> EvaluationStatus.PENDING.equals(item.getStatus()) && item.getPointsObtained() == null)
                .orElse(false);
    }

    private void count(final String result) {
        meters.counter(RESULTS_METRIC, RESULT_TAG, result).increment();
    }
}
