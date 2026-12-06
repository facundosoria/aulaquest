package ar.edu.utn.frc.tup.p4.sokoban.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A movement requested by the student.
 * @param direction one of up, down, left or right
 */
public record MoveRequest(@JsonProperty("direction") String direction) {
}
