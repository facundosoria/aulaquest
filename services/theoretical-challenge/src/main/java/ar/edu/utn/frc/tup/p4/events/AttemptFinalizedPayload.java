package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Payload de {@code ATTEMPT_FINALIZED} (HU65 CA4, G04-HU82): el intento quedo congelado, por la
 * entrega del alumno o por vencimiento.
 *
 * <p>{@code submittedAt} es el instante en que este servicio congelo el intento, el mismo que
 * devuelve {@code GET .../finalized}. Con la entrega del alumno es el de la entrega; con el
 * vencimiento es el de cuando se proceso {@code ATTEMPT_EXPIRED}. Le permite al motor decidir si la
 * entrega es tardia sin consultar al gateway. El campo es aditivo: {@code eventVersion} sigue en 1.</p>
 *
 * @param attemptId   el intento del motor
 * @param submittedAt cuando se congelo, en UTC
 */
public record AttemptFinalizedPayload(@JsonProperty("attempt_id") String attemptId,
                                      @JsonProperty("submitted_at") Instant submittedAt) {
}
