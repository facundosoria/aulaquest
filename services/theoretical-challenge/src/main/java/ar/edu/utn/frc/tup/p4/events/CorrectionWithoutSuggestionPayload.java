package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Payload de {@code MANUAL_CORRECTION_WITHOUT_SUGGESTION} (HU96-CA2), acordado con Social y Notificaciones
 * (Tema 11) el 18/10: vencio el plazo del profesor y estas respuestas no tienen una sugerencia que el
 * sistema pueda asentar. Si el profesor no las corrige, la entrega a la que pertenece cada una vence sin
 * nota, aunque sus otras respuestas tengan sugerencia.
 *
 * @param recipientUserId        el profesor, autor del contenido
 * @param challengeId            el desafio del motor
 * @param contentId              el cuestionario
 * @param targetUrl              la ruta relativa del front a la cola de correccion
 * @param withoutSuggestionCount cuantas respuestas de la tanda no tienen una sugerencia usable
 * @param editableUntil          hasta cuando el profesor puede corregirlas, en UTC
 * @param editableUntilLabel     el mismo instante en hora de Argentina, ya formateado para la plantilla
 */
public record CorrectionWithoutSuggestionPayload(@JsonProperty("recipient_user_id") String recipientUserId,
                                                 @JsonProperty("challenge_id") String challengeId,
                                                 @JsonProperty("content_id") String contentId,
                                                 @JsonProperty("target_url") String targetUrl,
                                                 @JsonProperty("without_suggestion_count") int withoutSuggestionCount,
                                                 @JsonProperty("editable_until") Instant editableUntil,
                                                 @JsonProperty("editable_until_label") String editableUntilLabel) {
}
