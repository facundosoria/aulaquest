package ar.edu.utn.frc.tup.p4.sokoban.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * The gate that stopped a move, so that the client can open its snippet popup.
 * @param id the gate identifier
 * @param topic short subject
 * @param description statement of the snippet
 */
public record BlockedGateResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("topic") String topic,
        @JsonProperty("description") String description) {
}
