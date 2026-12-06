package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Payload de {@code INTEGRITY_REVIEW_REQUESTED} (HU117), el pedido al Tema 11 de la notificacion in-app que
 * le llega al alumno cuando el profesor lo contacta por una alerta de integridad. Ver
 * propuestas/hu117-pedido-t11-notificaciones.md.
 *
 * <p>Va a {@code notifications.events} con clave {@code student_id}, politica STUDENT. No lleva datos de la
 * alerta ni de lo que se detecto: la conversacion queda entre el profesor y el alumno.</p>
 *
 * <p>{@code course_id}, {@code challenge_title} y {@code teacher_name} los nombra el pedido, pero este servicio
 * no los conoce: van en {@code null} hasta que Tema 11 confirme si sobran o si hay que sumar otra fuente.</p>
 *
 * @param studentId      el alumno destino, sacado del borrador de la entrega (nunca del pedido)
 * @param courseId       el curso del desafio, o {@code null} si este servicio no lo conoce
 * @param challengeId    el desafio del motor, o {@code null} si el contenido no lo tiene
 * @param challengeTitle el titulo del desafio, o {@code null} si este servicio no lo conoce
 * @param teacherId      el profesor que contacta
 * @param teacherName    el nombre del profesor, o {@code null} si este servicio no lo conoce
 * @param message        el texto del profesor, de 1 a 500 caracteres
 * @param requestedAt    cuando el profesor hizo el contacto, en UTC
 */
public record IntegrityReviewRequestedPayload(@JsonProperty("student_id") String studentId,
                                              @JsonProperty("course_id") String courseId,
                                              @JsonProperty("challenge_id") String challengeId,
                                              @JsonProperty("challenge_title") String challengeTitle,
                                              @JsonProperty("teacher_id") String teacherId,
                                              @JsonProperty("teacher_name") String teacherName,
                                              @JsonProperty("message") String message,
                                              @JsonProperty("requested_at") Instant requestedAt) {
}
