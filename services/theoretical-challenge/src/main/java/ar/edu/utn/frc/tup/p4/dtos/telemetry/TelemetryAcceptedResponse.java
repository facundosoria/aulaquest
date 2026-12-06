package ar.edu.utn.frc.tup.p4.dtos.telemetry;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Acuse HU113: cantidad de eventos aceptados, incluidos reintentos idempotentes.
 * @param accepted cantidad aceptada
 */
public record TelemetryAcceptedResponse(@JsonProperty("accepted") int accepted) {
}
