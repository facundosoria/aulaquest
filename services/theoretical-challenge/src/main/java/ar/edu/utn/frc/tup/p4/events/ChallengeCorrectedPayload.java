package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * Payload de {@code CHALLENGE_CORRECTED}: la nota final de un intento.
 *
 * <p>Es el mismo payload que publica el G05. Es minimo a proposito: el motor resuelve
 * el alumno y el desafio desde el intento, y decide el aprobado con su propio umbral.</p>
 *
 * @param attemptId el intento del motor que se corrigio
 * @param quality   la nota, de 0 a 100 con dos decimales; {@code null} si no hay
 * @param status    {@code COMPLETED} o {@code ERROR}; el {@code NO_COMPILE} del G05 no aplica a teoricos
 */
public record ChallengeCorrectedPayload(@JsonProperty("attempt_id") String attemptId, BigDecimal quality,
                                        String status) {
}
