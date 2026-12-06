package ar.edu.utn.frc.tup.p4.sokoban.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A snippet submitted to open a gate.
 * @param code the snippet written by the student
 * @param direction the move that would land on the gate, revalidated by the server
 */
public record GateAttemptRequest(
        @JsonProperty("code") String code,
        @JsonProperty("direction") String direction) {
}
