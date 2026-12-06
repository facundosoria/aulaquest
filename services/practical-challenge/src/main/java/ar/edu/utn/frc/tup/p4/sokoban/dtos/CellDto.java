package ar.edu.utn.frc.tup.p4.sokoban.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A grid position on the wire. Components are boxed so that a missing coordinate is reported as an invalid level
 * instead of silently becoming zero.
 * @param row the zero-based row
 * @param col the zero-based column
 */
@SuppressWarnings("PMD.CommentSize")
public record CellDto(@JsonProperty("row") Integer row, @JsonProperty("col") Integer col) {
}
