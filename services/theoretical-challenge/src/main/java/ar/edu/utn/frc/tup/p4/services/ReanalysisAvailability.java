package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.corrections.ReanalysisResponse;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.AiOutcome;
import ar.edu.utn.frc.tup.p4.models.ReanalysisUnavailableReason;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import tools.jackson.databind.json.JsonMapper;

/**
 * Re-analisis - La regla de cuando se puede pedir un re-analisis de la sugerencia, la misma para el pedido y para la
 * cola: lo que la cola dice que esta disponible es lo que el pedido acepta.
 *
 * <p>Se puede con la respuesta sin nota, dentro del plazo, sin traspaso a la IA (HU96), con una sugerencia guardada
 * ({@code SUGGESTED}) en la que la IA se intento ({@code ai_outcome} {@code APPLIED} o {@code UNAVAILABLE}), con la
 * correccion con IA de la pregunta encendida, sin otro re-analisis en curso y por debajo del tope. Sin IA el camino del
 * Tema 07 es deterministico y re-analizar no aporta: con {@code NOT_APPLIED} o sin {@code ai_outcome} el re-analisis
 * fallaria al toque (contrato comun, 2026-11-10).</p>
 *
 * @param graded              si la respuesta ya tiene nota
 * @param deadlinePassed      si vencio el plazo de correccion
 * @param aiCorrection        si la pregunta tiene la correccion con IA, en la version con la que se corrige
 * @param suggestionAiOutcome el {@code ai_outcome} de la sugerencia vigente ({@link #aiOutcomeOf}), o {@code null}
 * @param max                 el tope de re-analisis por respuesta
 */
public record ReanalysisAvailability(boolean graded, boolean deadlinePassed, boolean aiCorrection,
                                     AiOutcome suggestionAiOutcome, int max) {

    /**
     * El {@code ai_outcome} de la sugerencia guardada, leido con {@link AiOutcome#ofDetail}, igual que la
     * vista de la sugerencia: un valor desconocido es {@code UNAVAILABLE} y uno ausente, {@code null}.
     *
     * @param mapper para leer el detalle
     * @param entry  la entrada de la cola, o {@code null}
     * @return el resultado de la IA, o {@code null} si no hay sugerencia o no lo trae
     */
    public static AiOutcome aiOutcomeOf(final JsonMapper mapper, final ManualCorrectionEntity entry) {
        if (entry == null) {
            return null;
        }
        return AiOutcome.ofDetail(OpenAnswerTexts.read(mapper, entry.getSuggestionDetail()));
    }

    /**
     * Por que no se puede pedir un re-analisis, en el orden del contrato.
     *
     * @param entry la entrada de la cola, o {@code null} si no tiene
     * @return el motivo, o {@code null} si se puede
     */
    public ReanalysisUnavailableReason reasonFor(final ManualCorrectionEntity entry) {
        final ReanalysisUnavailableReason reason;
        if (graded) {
            reason = ReanalysisUnavailableReason.GRADED;
        } else if (deadlinePassed) {
            reason = ReanalysisUnavailableReason.DEADLINE_PASSED;
        } else if (entry != null && entry.getHandedToAiAt() != null) {
            reason = ReanalysisUnavailableReason.HANDED_TO_AI;
        } else if (entry == null || entry.getSuggestionStatus() != SuggestionStatus.SUGGESTED) {
            reason = ReanalysisUnavailableReason.NO_SUGGESTION;
        } else if (!aiCorrection) {
            reason = ReanalysisUnavailableReason.NO_AI_CORRECTION;
        } else if (suggestionAiOutcome != AiOutcome.APPLIED && suggestionAiOutcome != AiOutcome.UNAVAILABLE) {
            reason = ReanalysisUnavailableReason.NO_AI_RESULT;
        } else if (entry.isReanalysisInProgress()) {
            reason = ReanalysisUnavailableReason.IN_PROGRESS;
        } else if (entry.getReanalysisCount() >= max) {
            reason = ReanalysisUnavailableReason.LIMIT_REACHED;
        } else {
            reason = null;
        }
        return reason;
    }

    /**
     * Lo que ve el front del re-analisis de una respuesta.
     *
     * @param entry la entrada de la cola, o {@code null} si no tiene
     * @return el estado, la cuenta, el tope y si se puede pedir otro
     */
    public ReanalysisResponse viewOf(final ManualCorrectionEntity entry) {
        final ReanalysisUnavailableReason reason = reasonFor(entry);
        return new ReanalysisResponse(entry == null ? null : entry.getReanalysisStatus(),
                entry == null ? 0 : entry.getReanalysisCount(), max, reason == null, reason);
    }
}
