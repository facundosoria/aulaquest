package ar.edu.utn.frc.tup.p4.sokoban.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * The complete level a professor creates or replaces.
 * @param gridWidth number of columns, between 4 and 20
 * @param gridHeight number of rows, between 4 and 20
 * @param walls the wall cells
 * @param playerStart the initial player cell
 * @param boxStart the initial box cell
 * @param goal the cell the box must reach
 * @param gates the code gates
 */
@SuppressWarnings("PMD.CommentSize")
public record SokobanLevelRequest(
        @JsonProperty("grid_width") Integer gridWidth,
        @JsonProperty("grid_height") Integer gridHeight,
        @JsonProperty("walls") List<CellDto> walls,
        @JsonProperty("player_start") CellDto playerStart,
        @JsonProperty("box_start") CellDto boxStart,
        @JsonProperty("goal") CellDto goal,
        @JsonProperty("gates") List<GateRequest> gates) {
}
