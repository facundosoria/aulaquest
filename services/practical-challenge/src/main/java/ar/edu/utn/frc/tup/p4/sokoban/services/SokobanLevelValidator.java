package ar.edu.utn.frc.tup.p4.sokoban.services;

import ar.edu.utn.frc.tup.p4.sokoban.domain.Cell;
import ar.edu.utn.frc.tup.p4.sokoban.domain.GateCheck;
import ar.edu.utn.frc.tup.p4.sokoban.domain.GateDefinition;
import ar.edu.utn.frc.tup.p4.sokoban.domain.LevelDefinition;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.CellDto;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.GateCheckDto;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.GateRequest;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.SokobanLevelRequest;
import ar.edu.utn.frc.tup.p4.sokoban.exceptions.SokobanError;
import ar.edu.utn.frc.tup.p4.sokoban.exceptions.SokobanException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Structural validation of a level sent by a professor. Every failure names the offending coordinate or gate.
 *
 * <p>Known limitation, by design: solvability is not checked. A gate that seals the only path to the box is
 * accepted, because proving a level solvable is out of the scope of this subsystem.
 */
@SuppressWarnings("PMD.CommentSize")
final class SokobanLevelValidator {

    /** Smallest accepted grid side. */
    static final int MIN_SIZE = 4;

    /** Largest accepted grid side. */
    static final int MAX_SIZE = 20;

    /** Largest accepted number of checks in one gate. */
    static final int MAX_CHECKS = 20;

    /** Largest accepted length of a gate topic, shared with the column. */
    static final int MAX_TOPIC = 120;

    /** Largest accepted length of a gate description. */
    static final int MAX_DESCRIPTION = 4000;

    /** Largest accepted length of a pattern or of a missing message. */
    static final int MAX_PATTERN = 500;

    private SokobanLevelValidator() {
    }

    static LevelDefinition validate(SokobanLevelRequest request) {
        if (request == null) {
            throw invalid("The level body is required");
        }
        int width = dimension("grid_width", request.gridWidth());
        int height = dimension("grid_height", request.gridHeight());
        List<Cell> walls = walls(request.walls(), width, height);
        Set<Cell> wallSet = new HashSet<>(walls);
        Map<Cell, String> used = new HashMap<>();
        Cell player = place("player_start", request.playerStart(), width, height, wallSet, used);
        Cell box = place("box_start", request.boxStart(), width, height, wallSet, used);
        Cell goal = place("goal", request.goal(), width, height, wallSet, used);
        List<GateDefinition> gates = gates(request.gates(), width, height, wallSet, used);
        return new LevelDefinition(width, height, walls, player, box, goal, gates);
    }

    private static int dimension(String label, Integer value) {
        if (value == null || value < MIN_SIZE || value > MAX_SIZE) {
            throw invalid(label + " must be between " + MIN_SIZE + " and " + MAX_SIZE + ", got " + value);
        }
        return value;
    }

    private static List<Cell> walls(List<CellDto> dtos, int width, int height) {
        List<Cell> walls = new ArrayList<>();
        Set<Cell> seen = new HashSet<>();
        List<CellDto> source = dtos == null ? List.of() : dtos;
        for (int index = 0; index < source.size(); index++) {
            Cell wall = cell("walls[" + index + "]", source.get(index), width, height);
            if (!seen.add(wall)) {
                throw invalid("walls[" + index + "] " + describe(wall) + " is duplicated");
            }
            walls.add(wall);
        }
        return walls;
    }

    private static Cell place(String label, CellDto dto, int width, int height, Set<Cell> walls,
            Map<Cell, String> used) {
        Cell cell = cell(label, dto, width, height);
        if (walls.contains(cell)) {
            throw invalid(label + " " + describe(cell) + " is on a wall");
        }
        String previous = used.putIfAbsent(cell, label);
        if (previous != null) {
            throw invalid(label + " " + describe(cell) + " overlaps " + previous);
        }
        return cell;
    }

    private static Cell cell(String label, CellDto dto, int width, int height) {
        if (dto == null || dto.row() == null || dto.col() == null) {
            throw invalid(label + " is required with row and col");
        }
        Cell cell = new Cell(dto.row(), dto.col());
        if (cell.row() < 0 || cell.row() >= height || cell.col() < 0 || cell.col() >= width) {
            throw invalid(label + " " + describe(cell) + " is outside the " + width + "x" + height + " grid");
        }
        return cell;
    }

    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    private static List<GateDefinition> gates(List<GateRequest> requests, int width, int height, Set<Cell> walls,
            Map<Cell, String> used) {
        List<GateDefinition> gates = new ArrayList<>();
        List<GateRequest> source = requests == null ? List.of() : requests;
        for (int index = 0; index < source.size(); index++) {
            String label = "gates[" + index + "]";
            GateRequest request = source.get(index);
            if (request == null) {
                throw invalid(label + " is required");
            }
            Cell cell = place(label, new CellDto(request.row(), request.col()), width, height, walls, used);
            gates.add(new GateDefinition(cell, text(label + ".topic", request.topic(), MAX_TOPIC),
                    text(label + ".description", request.description(), MAX_DESCRIPTION),
                    checks(label, cell, request.checks())));
        }
        return gates;
    }

    private static List<GateCheck> checks(String label, Cell cell, List<GateCheckDto> dtos) {
        if (dtos == null || dtos.isEmpty() || dtos.size() > MAX_CHECKS) {
            throw invalid(label + " " + describe(cell) + " needs between 1 and " + MAX_CHECKS + " checks");
        }
        List<GateCheck> checks = new ArrayList<>();
        for (int index = 0; index < dtos.size(); index++) {
            String where = label + ".checks[" + index + "]";
            GateCheckDto dto = dtos.get(index);
            if (dto == null) {
                throw invalid(where + " is required");
            }
            String pattern = text(where + ".pattern", dto.pattern(), MAX_PATTERN);
            compile(where, pattern);
            checks.add(new GateCheck(pattern, text(where + ".missing_message", dto.missingMessage(), MAX_PATTERN)));
        }
        return checks;
    }

    private static void compile(String where, String pattern) {
        try {
            Pattern.compile(pattern);
        } catch (PatternSyntaxException syntax) {
            throw new SokobanException(SokobanError.INVALID_LEVEL,
                    where + ".pattern is not a valid regular expression: " + syntax.getDescription(), syntax);
        }
    }

    private static String text(String label, String value, int maxLength) {
        if (value == null || value.isBlank()) {
            throw invalid(label + " must not be blank");
        }
        if (value.length() > maxLength) {
            throw invalid(label + " must have at most " + maxLength + " characters");
        }
        return value;
    }

    private static String describe(Cell cell) {
        return "(row " + cell.row() + ", col " + cell.col() + ")";
    }

    private static SokobanException invalid(String detail) {
        return new SokobanException(SokobanError.INVALID_LEVEL, detail);
    }
}
