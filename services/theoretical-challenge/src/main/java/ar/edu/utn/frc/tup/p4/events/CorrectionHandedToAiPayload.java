package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Payload de {@code MANUAL_CORRECTION_HANDED_TO_AI} (HU96-CA2), acordado con Social y Notificaciones
 * (Tema 11) el 18/10: vencio el plazo del profesor y estas respuestas tienen una nota sugerida por la IA
 * que el sistema va a asentar si el profesor no la cambia.
 *
 * <p>Sus plantillas no tienen condicionales: por eso las respuestas con sugerencia y las sin sugerencia
 * van en dos tipos distintos ({@link CorrectionWithoutSuggestionPayload}), y se publica solo el que tiene
 * respuestas.</p>
 *
 * @param recipientUserId     el profesor, autor del contenido
 * @param challengeId         el desafio del motor
 * @param contentId           el cuestionario
 * @param targetUrl           la ruta relativa del front a la cola de correccion
 * @param withSuggestionCount cuantas respuestas de la tanda tienen una sugerencia usable
 * @param editableUntil       hasta cuando el profesor puede cambiar esas notas, en UTC
 * @param editableUntilLabel  el mismo instante en hora de Argentina, ya formateado para la plantilla
 */
public record CorrectionHandedToAiPayload(@JsonProperty("recipient_user_id") String recipientUserId,
                                          @JsonProperty("challenge_id") String challengeId,
                                          @JsonProperty("content_id") String contentId,
                                          @JsonProperty("target_url") String targetUrl,
                                          @JsonProperty("with_suggestion_count") int withSuggestionCount,
                                          @JsonProperty("editable_until") Instant editableUntil,
                                          @JsonProperty("editable_until_label") String editableUntilLabel) {
}
