package ar.edu.utn.frc.tup.p4.dtos.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/**
 * HU65 CA1 - El acuse de la apertura. No devuelve el alumno ni el contenido: el motor
 * ya los conoce y la respuesta no tiene por que repetirlos.
 *
 * <p>{@code status} es siempre {@code STARTED}: el motor valida ese campo en la respuesta
 * del G05 y asi puede usar el mismo cliente para los dos correctores.</p>
 *
 * @param attemptId              el intento abierto
 * @param theoreticalChallengeId el desafio del intento
 * @param status                 {@code STARTED}
 */
@Schema(description = "Intento abierto")
public record AttemptStartedResponse(@JsonProperty("attempt_id") UUID attemptId,
                                     @JsonProperty("theoretical_challenge_id") UUID theoreticalChallengeId,
                                     @Schema(example = STARTED) String status) {

    /** El unico estado con el que se responde una apertura. */
    public static final String STARTED = "STARTED";

    /**
     * El acuse de un intento abierto.
     *
     * @param attempt   el intento abierto
     * @param challenge el desafio del intento
     * @return el acuse con estado {@code STARTED}
     */
    public static AttemptStartedResponse started(final UUID attempt, final UUID challenge) {
        return new AttemptStartedResponse(attempt, challenge, STARTED);
    }
}
