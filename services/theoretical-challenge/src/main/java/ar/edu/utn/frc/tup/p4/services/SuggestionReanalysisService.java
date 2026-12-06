package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CorrectionSuggestionSettings;
import ar.edu.utn.frc.tup.p4.dtos.corrections.ReanalysisResponse;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.ReanalysisUnavailableReason;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Re-analisis de la sugerencia - El profesor le pide a la IA que rehaga el analisis de una respuesta abierta de la
 * cola, con o sin una aclaracion propia.
 *
 * <p>Va en dos tiempos, como la sugerencia de la HU91 ({@link CorrectionSuggestionService}): {@link #request} solo
 * deja el pedido marcado, con la evaluacion bloqueada, y {@link SuggestionReanalysisSweep}, desde el mismo barrido,
 * llama al Tema 07 fuera de toda transaccion y guarda el resultado con la evaluacion bloqueada otra vez.</p>
 *
 * <p>El re-analisis tiene su propio estado ({@code reanalysis_status}) y nunca toca {@code suggestion_status}
 * mientras esta en curso: asi el respaldo lexico ({@code hasFallback}) y el cierre de la HU96 siguen viendo la
 * sugerencia anterior. Cada re-analisis usa una clave nueva ({@link SuggestionIdempotencyKey#ofReanalysis}) y solo
 * un resultado con {@code ai_outcome = APPLIED} reemplaza la sugerencia; cualquier otro es un fallo y la anterior
 * queda. El log nunca lleva la aclaracion del profesor, el enunciado ni la respuesta.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SuggestionReanalysisService {

    /** El mismo mensaje que da asentar una nota sobre una respuesta ya corregida. */
    static final String ALREADY_GRADED = "la correccion ya esta finalizada";

    /** El mensaje de una respuesta que no existe, el mismo de la cola. */
    private static final String CORRECTION_NOT_FOUND = "no existe la correccion";

    /** La cola, con la sugerencia y el re-analisis de cada respuesta. */
    private final ManualCorrectionRepository corrections;

    /** El detalle por pregunta, para ver si ya tiene nota. */
    private final EvaluationItemRepository evaluationItems;

    /** Las evaluaciones, que se bloquean antes de decidir. */
    private final EvaluationRepository evaluations;

    /** Dueno del contenido, igual que al aceptar la sugerencia. */
    private final ContentAccessGuard access;

    /** El tope de re-analisis por respuesta. */
    private final CorrectionSuggestionSettings settings;

    /** Para leer el {@code ai_outcome} de la sugerencia guardada. */
    private final JsonMapper mapper;

    /** El instante de cada paso (CI-76). */
    private final Clock clock;

    /**
     * Pide un re-analisis de la sugerencia de una respuesta. Solo lo marca: el barrido lo manda al Tema 07.
     *
     * <p>Se valida con la evaluacion bloqueada, el mismo bloqueo que toma el profesor al corregir, en el orden del
     * contrato: nota, plazo, traspaso a la IA, sugerencia original, {@code ai_correction}, re-analisis en curso y
     * tope.</p>
     *
     * @param teacherId    el profesor que trajo el gateway
     * @param correctionId la respuesta de la cola
     * @param context      la aclaracion para la IA, ya recortada, o {@code null}
     * @return el re-analisis en {@code REQUESTED}
     * @throws ResponseStatusException 404 si no existe, 403 si es de un contenido ajeno, 409 si no se puede pedir
     */
    @Transactional
    public ReanalysisResponse request(final String teacherId, final UUID correctionId, final String context) {
        final ManualCorrectionRepository.Target target = corrections.findTarget(correctionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, CORRECTION_NOT_FOUND));
        access.requireCorrector(access.forEvaluation(target.evaluationId()), teacherId);
        final EvaluationEntity evaluation = evaluations.lockById(target.evaluationId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, CORRECTION_NOT_FOUND));
        final ManualCorrectionEntity correction = corrections.findById(correctionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, CORRECTION_NOT_FOUND));
        final EvaluationItemEntity item = evaluationItems.findById(correction.getEvaluationItemId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, CORRECTION_NOT_FOUND));
        final Instant now = clock.instant();
        final ReanalysisAvailability availability = new ReanalysisAvailability(
                item.getPointsObtained() != null || EvaluationStatus.FINAL.equals(evaluation.getStatus()),
                deadlinePassed(evaluation, now),
                corrections.findGradingAiCorrection(correctionId).orElse(false),
                ReanalysisAvailability.aiOutcomeOf(mapper, correction), settings.maxReanalyses());
        final ReanalysisUnavailableReason reason = availability.reasonFor(correction);
        if (reason != null) {
            throw rejection(reason);
        }
        correction.requestReanalysis(teacherId, context, now);
        log.info("[REANALISIS] Re-analisis pedido | correctionId={} numero={} conContexto={}", correctionId,
                correction.getReanalysisCount(), context != null);
        return availability.viewOf(correction);
    }

    /**
     * Si vencio el plazo para corregir: la entrega vencio, o paso el corte del profesor (HU82, HU96), el mismo que
     * aplica {@link ManualGradingService} al asentar.
     *
     * @param evaluation la evaluacion
     * @param now        el instante actual
     * @return {@code true} si ya no se puede corregir
     */
    static boolean deadlinePassed(final EvaluationEntity evaluation, final Instant now) {
        final Instant cutoff = ManualGradingService.teacherCutoff(evaluation);
        return EvaluationStatus.EXPIRED.equals(evaluation.getStatus())
                || EvaluationStatus.PENDING.equals(evaluation.getStatus()) && cutoff != null && !now.isBefore(cutoff);
    }

    private ResponseStatusException rejection(final ReanalysisUnavailableReason reason) {
        return switch (reason) {
            case GRADED -> new ResponseStatusException(HttpStatus.CONFLICT, ALREADY_GRADED);
            case DEADLINE_PASSED -> new TheoryException(TheoryErrorCode.THEORY_CORRECTION_DEADLINE_PASSED,
                    ManualGradingService.CORRECTION_EXPIRED);
            case IN_PROGRESS -> new TheoryException(TheoryErrorCode.THEORY_REANALYSIS_IN_PROGRESS,
                    "ya hay un nuevo analisis en curso para esta respuesta");
            case LIMIT_REACHED -> new TheoryException(TheoryErrorCode.THEORY_REANALYSIS_LIMIT_REACHED,
                    "se llego al maximo de nuevos analisis para esta respuesta",
                    Map.of("max", settings.maxReanalyses()));
            case HANDED_TO_AI, NO_SUGGESTION, NO_AI_CORRECTION, NO_AI_RESULT -> new TheoryException(
                    TheoryErrorCode.THEORY_REANALYSIS_NOT_AVAILABLE,
                    "la respuesta no admite un nuevo analisis de la IA", Map.of("reason", reason.name()));
        };
    }
}
