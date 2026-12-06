package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/**
 * La versión formativa del perfil de uso de IA, para el alumno cuando el intento ya está cerrado. No incluye
 * patrones, turnos, umbrales, similitud ni señales de integridad. No cambia la nota.
 *
 * @param attemptId el intento
 * @param available false cuando el intento no usó IA
 * @param profileVersion versión del cálculo
 * @param summary resumen en números
 * @param feedback fortalezas, cosas a mejorar y notas; el texto lo arma el front
 */
@SuppressWarnings("PMD.CommentSize")
public record AiUsageFeedbackResponse(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("available") boolean available,
        @JsonProperty("profile_version") String profileVersion,
        @JsonProperty("summary") Summary summary,
        @JsonProperty("feedback") List<Item> feedback) {

    /** Copia la lista para que el valor sea inmutable. */
    public AiUsageFeedbackResponse {
        feedback = List.copyOf(feedback);
    }

    /**
     * Resumen en números.
     *
     * @param promptsTotal pedidos al asistente
     * @param turnsTotal turnos
     * @param ownCodeRatio parte de las líneas conocidas que escribió el alumno
     * @param verifiedChangesRatio parte de los cambios del agente que el alumno ejecutó para verificar
     * @param intents pedidos por intención
     */
    public record Summary(
            @JsonProperty("prompts_total") long promptsTotal,
            @JsonProperty("turns_total") long turnsTotal,
            @JsonProperty("own_code_ratio") double ownCodeRatio,
            @JsonProperty("verified_changes_ratio") double verifiedChangesRatio,
            @JsonProperty("intents") AiUsageProfileResponse.Intents intents) {
    }

    /**
     * Un item de feedback.
     *
     * @param code el código del mensaje
     * @param kind STRENGTH, IMPROVE o NOTE
     * @param params números que el texto necesita
     */
    public record Item(
            @JsonProperty("code") String code,
            @JsonProperty("kind") String kind,
            @JsonProperty("params") Map<String, Number> params) {

        /** Copia el mapa para que el valor sea inmutable. */
        public Item {
            params = Map.copyOf(params);
        }
    }
}
