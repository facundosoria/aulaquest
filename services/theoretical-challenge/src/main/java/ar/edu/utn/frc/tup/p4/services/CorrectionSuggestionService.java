package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CorrectionSuggestionSettings;
import ar.edu.utn.frc.tup.p4.dtos.llm.OpenAnswerCorrectionResponse;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository.SuggestionOrigin;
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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * HU91 (#10479, #8458): pide al Tema 07 la sugerencia de correccion de cada respuesta abierta de la cola
 * y la guarda, sin que nunca cambie la nota.
 *
 * <p>Va en dos tiempos, para que el alumno nunca espere la llamada:</p>
 * <ol>
 *   <li>{@link #prepare}, dentro de la transaccion del cierre: cada respuesta abierta queda
 *       {@code REQUESTED} si hay a quien pedirla, o {@code NO_ORIGIN} si no (D3). Si el profesor no pidio la
 *       correccion con IA de su pregunta ({@code ai_correction}, HU123), se pide igual pero solo sin IA. Una
 *       pregunta del generador se pide con su {@code origin}; una cargada a mano, con la cohorte del curso
 *       (HU111) y sin {@code origin}, para que el Tema 07 busque por enunciado.</li>
 *   <li>{@link #requestAwaiting}, desde un barrido: arma el pedido, llama al Tema 07 fuera de toda
 *       transaccion y guarda el resultado con la evaluacion bloqueada, el mismo bloqueo que toma el profesor
 *       al corregir.</li>
 * </ol>
 *
 * <p>La sugerencia nunca pisa una decision del profesor: si cuando llega la respuesta ya tiene nota, o la
 * evaluacion ya no esta {@code PENDING} o vencio, se descarta (HU91-CA5). Una falla del Tema 07 deja la
 * respuesta en la cola manual sin sugerencia (HU91-CA3). El log nunca lleva el enunciado, la respuesta, la
 * rubrica ni lo que responde el Tema 07.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CorrectionSuggestionService {

    /** La cola, con el estado de cada sugerencia. */
    private final ManualCorrectionRepository corrections;

    /** El detalle por pregunta, para ver si ya tiene nota. */
    private final EvaluationItemRepository evaluationItems;

    /** Las evaluaciones, que se bloquean antes de guardar. */
    private final EvaluationRepository evaluations;

    /** El corrector de preguntas abiertas del Tema 07. */
    private final LlmCorrectionPort llm;

    /** El lote del barrido y cuanto se reintenta un pedido en curso. */
    private final CorrectionSuggestionSettings settings;

    /** Una transaccion para leer y otra para guardar: la llamada al Tema 07 queda afuera. */
    private final TransactionTemplate transactions;

    /** Para leer el snapshot y la rubrica, y armar el detalle de la sugerencia. */
    private final JsonMapper mapper;

    /** El instante de cada paso (CI-76). */
    private final Clock clock;

    /** Para contar la respuesta en blanco en la misma metrica que los pedidos al Tema 07. */
    private final MeterRegistry meters;

    /** Abre un span por pedido (cambio 4) para que el RestClient autoconfigurado emita el {@code traceparent}. */
    private final ObservationRegistry observations;

    /** The organizations whose persisted work is swept separately. */
    private final TenantJobOrganizations organizations;

    /** El nombre del span de cada pedido de sugerencia al Tema 07. */
    private static final String SUGGESTION_OBSERVATION = "teoricos.llm.suggestion";

    /**
     * Marca que respuestas de una entrega recien cerrada esperan sugerencia. Corre en la transaccion del
     * cierre, despues de encolarlas: si el cierre falla, no queda ningun pedido a medias.
     *
     * @param entries las respuestas que la entrega acaba de encolar
     */
    public void prepare(final List<ManualCorrectionEntity> entries) {
        if (entries.isEmpty()) {
            return;
        }
        final Instant now = clock.instant();
        final Map<Long, SuggestionOrigin> origins = corrections.findSuggestionOrigins(
                        entries.stream().map(ManualCorrectionEntity::getEvaluationItemId).toList()).stream()
                .collect(Collectors.toMap(SuggestionOrigin::evaluationItemId, Function.identity()));
        int requested = 0;
        int withoutOrigin = 0;
        for (final ManualCorrectionEntity entry : entries) {
            final SuggestionOrigin origin = origins.get(entry.getEvaluationItemId());
            if (origin == null || origin.type() != ItemType.OPEN_ANSWER) {
                continue;
            }
            // HU123: se pide si viene del generador (con su origin) o si al menos tiene cohorte de curso (HU111),
            // para que el Tema 07 busque por enunciado. La marca ai_correction del profesor ya no decide si se
            // pide, sino como: sin ella el pedido lleva ai_correction=false y el Tema 07 corrige solo sin IA
            // (OpenAPI 4.48.0). Sin ninguna cohorte a la que rutear, queda NO_ORIGIN como hoy (D3).
            if (origin.comesFromTheGenerator() || origin.hasCourseCohort()) {
                entry.requestSuggestion(now);
                requested++;
            } else {
                entry.markWithoutOrigin(now);
                withoutOrigin++;
            }
        }
        log.info("[HU91] Respuestas abiertas encoladas | conSugerencia={} sinOrigen={}", requested, withoutOrigin);
    }

    /**
     * Una vuelta del barrido: pide la sugerencia de un lote de lo que la espera. Lo que no entra en el lote
     * queda para la proxima vuelta, y una respuesta que falla no frena al resto.
     *
     * @return cuantas respuestas quedaron con sugerencia en esta vuelta
     */
    public int requestAwaiting() {
        final Instant now = clock.instant();
        int suggested = 0;
        for (final UUID organizationId : organizations.findAll()) {
            final List<UUID> awaiting = corrections.findAwaitingSuggestion(organizationId,
                    SuggestionStatus.REQUESTED, now, now.minus(settings.retryDelay()),
                    PageRequest.of(0, settings.sweepBatchSize()));
            for (final UUID id : awaiting) {
                try {
                    if (request(id)) {
                        suggested++;
                    }
                } catch (RuntimeException ex) {
                    log.error("[HU91] No se pudo pedir o guardar la sugerencia | correctionId={}", id, ex);
                    recordFailedAttempt(id);
                }
            }
        }
        return suggested;
    }

    /**
     * HU91 (review B1) - Una falla al pedir o al guardar no deja la respuesta primera en cada vuelta: se
     * registra el intento, el barrido pasa a las demas y la reintenta despues de {@code retry-delay}. Pasado
     * {@code give-up-after} desde el primer pedido, queda sin sugerencia (HU91-CA3).
     *
     * @param correctionId la respuesta que fallo
     */
    private void recordFailedAttempt(final UUID correctionId) {
        try {
            transactions.executeWithoutResult(status -> corrections.findById(correctionId)
                    .filter(correction -> correction.getSuggestionStatus() == SuggestionStatus.REQUESTED)
                    .ifPresent(correction -> giveUpOrWait(correction, clock.instant())));
        } catch (RuntimeException ex) {
            log.error("[HU91] No se pudo registrar el intento fallido | correctionId={}", correctionId, ex);
        }
    }

    /**
     * Registra un intento sin sugerencia: la respuesta espera a otra vuelta o, pasado el plazo, queda sin
     * sugerencia.
     *
     * @param correction la respuesta, todavia {@code REQUESTED}
     * @param now        el instante del intento
     */
    private void giveUpOrWait(final ManualCorrectionEntity correction, final Instant now) {
        correction.recordAttempt(now);
        if (correction.gaveUpAt(now, settings.giveUpAfter())) {
            // Respaldo lexico: si la IA fallo alguna vez con el resultado sin IA, ese queda como sugerencia, aunque
            // el ultimo intento haya sido un timeout. D20 sigue valiendo: no trae score ni se asienta solo.
            if (correction.hasFallback()) {
                correction.promoteFallback(now);
                log.warn("[HU91] La IA no respondio: queda la sugerencia sin IA | correctionId={}", correction.getId());
            } else {
                correction.markSuggestionUnavailable();
                log.warn("[HU91] Se agoto el plazo para pedir la sugerencia: queda sin sugerencia | correctionId={}",
                        correction.getId());
            }
        }
    }

    /**
     * Pide y guarda la sugerencia de una respuesta, dentro de su propia observacion.
     *
     * <p>Cambio 4 - El span lo abre aca y no un {@code traceparent} armado a mano: con el span activo, el
     * {@code RestClient} autoconfigurado (ver {@code LlmClientConfig}) propaga el header correlacionado con los
     * logs y el colector, como pide el contrato del gateway ("never build the traceparent by hand"). Un pedido
     * por span = un trace por llamada al Tema 07, con el {@code traceId} en el MDC de sus logs.</p>
     *
     * @param correctionId la respuesta de la cola
     * @return {@code true} si quedo guardada una sugerencia
     */
    public boolean request(final UUID correctionId) {
        return Observation.createNotStarted(SUGGESTION_OBSERVATION, observations)
                .observe(() -> requestOnce(correctionId));
    }

    private boolean requestOnce(final UUID correctionId) {
        final Optional<SuggestionSource> found = transactions.execute(status -> {
            final Instant now = clock.instant();
            final Optional<SuggestionSource> source = corrections.findSuggestionSource(
                    correctionId, SuggestionStatus.REQUESTED, now);
            if (source.isEmpty() || corrections.claimSuggestion(correctionId, SuggestionStatus.REQUESTED,
                    now, now.minus(settings.retryDelay())) == 0) {
                return Optional.empty();
            }
            return source;
        });
        if (found == null || found.isEmpty()) {
            return false;
        }
        final SuggestionSource source = found.get();
        final String answer = OpenAnswerTexts.answerText(
                OpenAnswerTexts.responsesByVersion(mapper, source.answersSnapshot()).get(source.itemVersionId()));
        final LlmCorrectionPort.Outcome outcome;
        if (answer == null || answer.isBlank()) {
            // El Tema 07 la rechazaria con 400: no se gasta el pedido, y queda para el profesor sin sugerencia.
            log.info("[HU91] Respuesta abierta en blanco: queda sin sugerencia | correctionId={}", correctionId);
            meters.counter(LlmCorrectionPort.REQUESTS_METRIC, LlmCorrectionPort.OUTCOME_TAG,
                    LlmCorrectionPort.Failure.BLANK_ANSWER.tag()).increment();
            outcome = new LlmCorrectionPort.Unavailable(LlmCorrectionPort.Failure.BLANK_ANSWER);
        } else {
            // HU123: la ruta usa la cohorte del pedido de generacion; sin origen, la del curso del item (HU111).
            final UUID routeCohort = source.courseCohortId() != null
                    ? source.courseCohortId() : source.itemCourseCohortId();
            // HU112: use the organization from persisted content; never infer it from context or a default.
            // llm 4.109.0: los terminos que dejo el profesor; con su revision, la clave es otra.
            final ManualCorrectionRepository.CorrectorInputs inputs = corrections
                    .findCorrectorInputs(source.evaluationItemId()).orElse(TeacherCorrectorInputs.NONE);
            outcome = llm.suggest(source.organizationId(), routeCohort, TeacherCorrectorInputs.apply(mapper,
                            OpenAnswerCorrectionBody.of(mapper, source, answer), inputs),
                    TeacherCorrectorInputs.suggestionKey(source.evaluationItemId(), inputs));
        }
        return Boolean.TRUE.equals(transactions.execute(status -> save(source, outcome)));
    }

    // Con la evaluacion bloqueada se vuelve a mirar: el profesor, el barrido de HU82 o el finalizador
    // pudieron decidir entre la lectura y la respuesta del Tema 07.
    private boolean save(final SuggestionSource source, final LlmCorrectionPort.Outcome outcome) {
        final Instant now = clock.instant();
        final EvaluationEntity evaluation = evaluations.lockById(source.evaluationId()).orElse(null);
        final ManualCorrectionEntity correction = corrections.findById(source.id()).orElse(null);
        if (evaluation == null || correction == null || !stillAwaiting(evaluation, correction, source, now)) {
            log.info("[HU91] La respuesta ya no espera sugerencia: se descarta | correctionId={}", source.id());
            return false;
        }
        return switch (outcome) {
            case LlmCorrectionPort.Suggested suggested -> {
                final OpenAnswerCorrectionResponse answer = suggested.correction();
                correction.recordSuggestion(answer.correct(), answer.reviewReason(),
                        Boolean.TRUE.equals(answer.suspectAnswer()), SuggestionDetailWriter.toJson(mapper, answer), now);
                log.info("[HU91] Sugerencia guardada | correctionId={} reviewReason={}", source.id(),
                        answer.reviewReason());
                yield true;
            }
            case LlmCorrectionPort.AiUnavailable aiUnavailable -> {
                final OpenAnswerCorrectionResponse lexical = aiUnavailable.correction();
                correction.keepFallback(Boolean.TRUE.equals(lexical.correct()), lexical.reviewReason(),
                        Boolean.TRUE.equals(lexical.suspectAnswer()), SuggestionDetailWriter.toJson(mapper, lexical));
                correction.recordUnavailableReason(aiUnavailable.reason());
                giveUpOrWait(correction, now);
                yield correction.hasSuggestion();
            }
            case LlmCorrectionPort.InProgress inProgress -> {
                giveUpOrWait(correction, now);
                yield false;
            }
            case LlmCorrectionPort.Unavailable unavailable -> {
                // D17: una falla pasajera (5xx, transporte o token) sigue esperando y se reintenta como el 409,
                // con la misma clave, hasta give-up-after; una falla no reintentable queda sin sugerencia al toque.
                // Avisos de IA: el motivo queda registrado para que el profesor sepa por que no hay correccion.
                if (unavailable.failure().retryable()) {
                    correction.recordUnavailableReason(unavailable.reason());
                    giveUpOrWait(correction, now);
                } else {
                    correction.markSuggestionUnavailable(unavailable.reason());
                    log.info("[HU91] Sin sugerencia, queda en la cola manual | correctionId={} motivo={}", source.id(),
                            unavailable.failure().tag());
                }
                yield false;
            }
        };
    }

    private boolean stillAwaiting(final EvaluationEntity evaluation, final ManualCorrectionEntity correction,
                                  final SuggestionSource source, final Instant now) {
        if (correction.getSuggestionStatus() != SuggestionStatus.REQUESTED
                || !EvaluationStatus.PENDING.equals(evaluation.getStatus())
                || evaluation.getCorrectionDueAt() != null && !now.isBefore(evaluation.getCorrectionDueAt())) {
            return false;
        }
        return evaluationItems.findById(source.evaluationItemId())
                .map(item -> EvaluationStatus.PENDING.equals(item.getStatus()) && item.getPointsObtained() == null)
                .orElse(false);
    }

}
