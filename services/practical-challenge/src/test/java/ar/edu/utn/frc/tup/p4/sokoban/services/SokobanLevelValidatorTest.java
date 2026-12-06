package ar.edu.utn.frc.tup.p4.sokoban.services;

import ar.edu.utn.frc.tup.p4.sokoban.domain.LevelDefinition;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.CellDto;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.GateCheckDto;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.GateRequest;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.SokobanLevelRequest;
import ar.edu.utn.frc.tup.p4.sokoban.exceptions.SokobanError;
import ar.edu.utn.frc.tup.p4.sokoban.exceptions.SokobanException;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SokobanLevelValidatorTest {

    private static GateRequest gate(int row, int col) {
        return new GateRequest(row, col, "Maps", "Use a map",
                List.of(new GateCheckDto("put\\(", "Call put")));
    }

    private static SokobanLevelRequest level(UnaryOperator<List<GateRequest>> gates, List<CellDto> walls) {
        return new SokobanLevelRequest(6, 5, walls, new CellDto(1, 1), new CellDto(1, 3), new CellDto(1, 5),
                gates.apply(List.of(gate(1, 2))));
    }

    private static String detail(SokobanLevelRequest request) {
        SokobanException failure = assertThrows(SokobanException.class,
                () -> SokobanLevelValidator.validate(request));
        assertEquals(SokobanError.INVALID_LEVEL, failure.getError());
        return failure.getMessage();
    }

    @Test
    void acceptsAWellFormedLevel() {
        LevelDefinition definition = SokobanLevelValidator.validate(level(gates -> gates, List.of(new CellDto(2, 1))));

        assertEquals(6, definition.width());
        assertEquals(1, definition.gates().size());
        assertEquals(1, definition.walls().size());
    }

    @Test
    void rejectsADimensionOutOfRange() {
        SokobanLevelRequest request = new SokobanLevelRequest(3, 5, List.of(), new CellDto(0, 0),
                new CellDto(1, 1), new CellDto(2, 2), List.of());

        assertTrue(detail(request).contains("grid_width"));
    }

    @Test
    void rejectsACoordinateOutsideTheGrid() {
        SokobanLevelRequest request = level(gates -> List.of(gate(1, 9)), List.of());

        String message = detail(request);

        assertTrue(message.contains("gates[0]") && message.contains("outside"), message);
    }

    @Test
    void rejectsAWallOnTheBox() {
        assertTrue(detail(level(gates -> gates, List.of(new CellDto(1, 3)))).contains("box_start"));
    }

    @Test
    void rejectsADuplicatedGate() {
        String message = detail(level(gates -> List.of(gate(2, 2), gate(2, 2)), List.of()));

        assertTrue(message.contains("overlaps gates[0]"), message);
    }

    @Test
    void rejectsADuplicatedWall() {
        assertTrue(detail(level(gates -> gates, List.of(new CellDto(3, 3), new CellDto(3, 3))))
                .contains("duplicated"));
    }

    @Test
    void rejectsAGateOverlappingThePlayer() {
        assertTrue(detail(level(gates -> List.of(gate(1, 1)), List.of())).contains("overlaps player_start"));
    }

    @Test
    void rejectsAGateWithoutChecks() {
        GateRequest bare = new GateRequest(2, 2, "Maps", "Use a map", List.of());

        assertTrue(detail(level(gates -> List.of(bare), List.of())).contains("needs between 1 and"));
    }

    @Test
    void rejectsAnInvalidRegularExpression() {
        GateRequest broken = new GateRequest(2, 2, "Maps", "Use a map",
                List.of(new GateCheckDto("(unclosed", "msg")));

        String message = detail(level(gates -> List.of(broken), List.of()));

        assertTrue(message.contains("checks[0].pattern") && message.contains("regular expression"), message);
    }

    @Test
    void rejectsMissingPartsAndBlankText() {
        assertTrue(detail(null).contains("required"));
        assertTrue(detail(new SokobanLevelRequest(6, 5, null, null, null, null, null)).contains("player_start"));
        GateRequest blank = new GateRequest(2, 2, " ", "Use a map", List.of(new GateCheckDto("a", "b")));
        assertTrue(detail(level(gates -> List.of(blank), List.of())).contains("topic"));
    }
}
