package ar.edu.utn.frc.tup.p4.sokoban.services;

import ar.edu.utn.frc.tup.p4.sokoban.domain.Board;
import ar.edu.utn.frc.tup.p4.sokoban.domain.Cell;
import ar.edu.utn.frc.tup.p4.sokoban.entities.SokobanGateEntity;
import ar.edu.utn.frc.tup.p4.sokoban.entities.SokobanLevelEntity;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A level with its gates, read as one consistent unit.
 * @param level the level row
 * @param gates the gates of the level
 */
record LoadedLevel(SokobanLevelEntity level, List<SokobanGateEntity> gates) {

    Board board() {
        Map<Cell, UUID> gateCells = new HashMap<>();
        for (SokobanGateEntity gate : gates) {
            gateCells.put(gateCell(gate), gate.getId());
        }
        return new Board(level.getGridWidth(), level.getGridHeight(), new HashSet<>(SokobanJson.cells(level.getWalls())),
                new Cell(level.getGoalRow(), level.getGoalCol()), gateCells);
    }

    Cell playerStart() {
        return new Cell(level.getPlayerStartRow(), level.getPlayerStartCol());
    }

    Cell boxStart() {
        return new Cell(level.getBoxStartRow(), level.getBoxStartCol());
    }

    Optional<SokobanGateEntity> gate(UUID gateId) {
        return gates.stream().filter(gate -> gate.getId().equals(gateId)).findFirst();
    }

    static Cell gateCell(SokobanGateEntity gate) {
        return new Cell(gate.getRowIndex(), gate.getColIndex());
    }
}
