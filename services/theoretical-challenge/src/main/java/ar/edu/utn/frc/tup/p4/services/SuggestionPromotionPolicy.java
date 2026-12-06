package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.CorrectionHandoffSettings;
import ar.edu.utn.frc.tup.p4.entities.ManualCorrectionEntity;
import ar.edu.utn.frc.tup.p4.models.AiOutcome;
import ar.edu.utn.frc.tup.p4.models.ReviewReason;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * HU96: si la sugerencia de la IA (HU91) de una respuesta se puede asentar sin el profesor.
 *
 * <p>Es una lista cerrada (revision de Codex, ronda 6): una sugerencia guardada ({@code SUGGESTED}), sin
 * marca de respuesta sospechosa, y con un motivo de {@code auto-promote-reasons}. Todo lo demas queda para
 * el profesor: lo cargado a mano ({@code NO_ORIGIN}), lo que fallo ({@code UNAVAILABLE}), lo que todavia
 * espera ({@code REQUESTED}), los motivos de duda y cualquier motivo nuevo del Tema 07, que la HU91 lee como
 * {@link ReviewReason#REVIEW}. La misma regla alimenta los avisos y el finalizador.</p>
 *
 * <p>Review del PR #108 (Agustin): ademas, la sugerencia tiene que venir del camino con IA
 * ({@code correction_path = AI}) y con {@code needs_review = false} explicito, los dos guardados por la HU91 en
 * {@code suggestion_detail}. Es la regla del registro de P-01 del Tema 07: el camino sin IA nunca da un
 * veredicto final y la similitud sola sugiere pero confirma el docente; solo el juez seguro puede salir sin
 * revision. Es fija, no configurable: si falta el dato o no se puede leer, la respuesta queda para el
 * profesor.</p>
 *
 * <p>D20 (acuerdo LLM-Teoricos 2026-10-23): ademas, el camino con IA tiene que haber corregido de verdad,
 * {@code ai_outcome = APPLIED}. Una falla tecnica ({@code UNAVAILABLE}), un valor desconocido o un
 * {@code ai_outcome} ausente (una sugerencia vieja, de antes de la rubrica del docente) nunca se asienta sin
 * el profesor, aunque su motivo este en {@code auto-promote-reasons}: una falla tecnica no es una nota.</p>
 *
 * <p><strong>Hoy el auto-asentado esta apagado, a proposito.</strong> Con el contrato 4.14.0 {@code needs_review}
 * es siempre {@code true}, y los motivos nuevos ({@code RUBRIC_MET}/{@code RUBRIC_NOT_MET}) no estan en
 * {@code auto-promote-reasons} (sigue {@code JUDGED_CONFIDENT}, que el contrato ya no produce). Por cualquiera de
 * las dos, {@link #isPromotable} da {@code false} para toda sugerencia del camino con rubrica y el docente
 * confirma todo (D3). No se quita la condicion de {@code needs_review}: cuando el contrato vuelva a mandar un
 * veredicto seguro, el auto-asentado se reactiva sin tocar esta clase.</p>
 */
@Component
@RequiredArgsConstructor
public class SuggestionPromotionPolicy {

    /** El camino del Tema 07 que paso por el modelo juez. */
    static final String AI_PATH = "AI";

    /** Los motivos promovibles. */
    private final CorrectionHandoffSettings settings;

    /** Para leer el detalle de la sugerencia. */
    private final JsonMapper mapper;

    /**
     * Si la respuesta tiene una sugerencia que el sistema puede asentar.
     *
     * @param correction la entrada de la cola, con su sugerencia
     * @return {@code true} si es promovible
     */
    public boolean isPromotable(final ManualCorrectionEntity correction) {
        return correction.hasSuggestion()
                && Boolean.FALSE.equals(correction.getSuggestionSuspect())
                && settings.autoPromoteReasons().contains(ReviewReason.of(correction.getSuggestionReason()))
                && confirmedByTheJudge(correction.getSuggestionDetail());
    }

    // Camino con IA y needs_review false, tal como los guardo la HU91, y ademas (D20) que la IA haya corregido
    // de verdad: ai_outcome APPLIED. Una falla tecnica (UNAVAILABLE), un valor desconocido o un ai_outcome
    // ausente -una sugerencia vieja, de antes de la rubrica del docente- nunca se asienta sin el profesor,
    // aunque su motivo este en auto-promote-reasons. Un detalle ausente o roto tampoco.
    private boolean confirmedByTheJudge(final String detail) {
        if (detail == null) {
            return false;
        }
        try {
            final JsonNode node = mapper.readTree(detail);
            return AiOutcome.APPLIED == AiOutcome.ofDetail(node)
                    && AI_PATH.equals(node.path("correction_path").asString(null))
                    && node.path("needs_review").isBoolean() && !node.path("needs_review").booleanValue();
        } catch (JacksonException ex) {
            return false;
        }
    }
}
