package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Payload de {@code MANUAL_CORRECTION_DUE_SOON} (HU96-CA1), acordado con Social y Notificaciones (Tema 11)
 * el 18/10: el preaviso al profesor de que su plazo de correccion vence pronto.
 *
 * <p>Va a {@code notifications.events} con la politica que lee {@code recipient_user_id}: le llega solo al
 * profesor. No lleva ningun dato del alumno ni el instante de cada respuesta (HU56, HU82): cuenta las
 * respuestas de una tanda y da el plazo mas proximo de la tanda.</p>
 *
 * @param recipientUserId   el profesor, autor del contenido
 * @param challengeId       el desafio del motor
 * @param contentId         el cuestionario
 * @param targetUrl         la ruta relativa del front a la cola de correccion
 * @param pendingCount      cuantas respuestas de la tanda esperan nota
 * @param teacherDueAt      el plazo mas proximo de la tanda, en UTC
 * @param teacherDueAtLabel el mismo plazo en hora de Argentina, ya formateado para la plantilla
 */
public record CorrectionDueSoonPayload(@JsonProperty("recipient_user_id") String recipientUserId,
                                       @JsonProperty("challenge_id") String challengeId,
                                       @JsonProperty("content_id") String contentId,
                                       @JsonProperty("target_url") String targetUrl,
                                       @JsonProperty("pending_count") int pendingCount,
                                       @JsonProperty("teacher_due_at") Instant teacherDueAt,
                                       @JsonProperty("teacher_due_at_label") String teacherDueAtLabel) {
}
