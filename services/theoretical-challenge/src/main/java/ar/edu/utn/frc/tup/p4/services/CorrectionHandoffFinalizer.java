package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * HU96-CA2: asienta las sugerencias de la IA de una entrega cuyo profesor no termino a tiempo, y publica la nota.
 *
 * <p>Todo o nada por evaluacion (revision de Codex, ronda 6): solo si <strong>todas</strong> las respuestas que
 * siguen sin nota tienen una sugerencia promovible ({@link SuggestionPromotionPolicy}). Promover a medias no
 * sirve: la evaluacion igual venceria sin nota. Con una que no es promovible no se toca nada y la HU82 la
 * vence en su momento.</p>
 *
 * <p>Corre siempre con la evaluacion ya bloqueada por quien llama, en su transaccion: la fase de cierre del
 * barrido de la HU96 y, antes de vencer, el barrido de la HU82 (revision de Codex de la implementacion, R1).
 * Asi una entrega que quedo fuera del lote del finalizador no se vence sin haberse mirado. Si el asiento
 * falla, la excepcion deshace la transaccion entera y la entrega se vuelve a mirar en la proxima vuelta.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CorrectionHandoffFinalizer {

    /** Las preguntas de la evaluacion, con lo que vale cada una. */
    private final EvaluationItemRepository details;

    /** Las entradas de la cola, con su sugerencia. */
    private final ManualCorrectionRepository corrections;

    /** Que sugerencias se pueden asentar sin el profesor. */
    private final SuggestionPromotionPolicy policy;

    /** El asiento con autor de sistema y su historial. */
    private final ManualCorrectionService manualCorrections;

    /**
     * Asienta las sugerencias si la entrega ya llego a su corte y todas sus respuestas pendientes son
     * promovibles.
     *
     * @param evaluation la evaluacion, ya bloqueada por quien llama
     * @param now        el instante del barrido
     * @return {@code true} si asento y publico la nota; {@code false} si no correspondia
     */
    public boolean tryFinalize(final EvaluationEntity evaluation, final Instant now) {
        if (evaluation.getFinalizeAt() == null || now.isBefore(evaluation.getFinalizeAt())
                || !ManualGradingService.acceptsSystemScore(evaluation, now)) {
            return false;
        }
        final List<EvaluationItemEntity> pending = details.findByEvaluationId(evaluation.getId()).stream()
                .filter(item -> item.getPointsObtained() == null)
                .toList();
        if (pending.isEmpty()) {
            return false;
        }
        // Revision de Codex de la implementacion, R02: con los mismos filtros de baja logica que la cola. Si una
        // pendiente, su pregunta del contenido, el contenido o su entrada se dieron de baja, no se asienta nada.
        final Set<Long> active = Set.copyOf(corrections.findActivePendingItemIds(evaluation.getId()));
        if (!pending.stream().allMatch(item -> item.getDeletedAt() == null && active.contains(item.getId()))) {
            return false;
        }
        final Map<Long, ManualCorrectionEntity> byItem = corrections.findByEvaluationItemIdInAndDeletedAtIsNull(
                        pending.stream().map(EvaluationItemEntity::getId).toList()).stream()
                .collect(Collectors.toMap(ManualCorrectionEntity::getEvaluationItemId, Function.identity()));
        final boolean allPromotable = pending.stream()
                .allMatch(item -> byItem.containsKey(item.getId()) && policy.isPromotable(byItem.get(item.getId())));
        if (!allPromotable) {
            return false;
        }
        for (final EvaluationItemEntity item : pending) {
            manualCorrections.acceptSuggestionAsSystem(evaluation, byItem.get(item.getId()), item.getContentItemId());
        }
        log.info("[HU96] Se asentaron las sugerencias de la IA y se publico la nota | evaluationId={} respuestas={}",
                evaluation.getId(), pending.size());
        return true;
    }
}
