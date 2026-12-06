package ar.edu.utn.frc.tup.p4.sokoban.services;

import ar.edu.utn.frc.tup.p4.sokoban.domain.Cell;
import ar.edu.utn.frc.tup.p4.sokoban.domain.GateCheck;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.AttemptStateResponse;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.BlockedGateResponse;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.CellDto;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.GateCheckDto;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.GateResponse;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.PublicGateResponse;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.PublicLevelResponse;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.SokobanLevelResponse;
import ar.edu.utn.frc.tup.p4.sokoban.entities.SokobanAttemptStateEntity;
import ar.edu.utn.frc.tup.p4.sokoban.entities.SokobanGateEntity;
import ar.edu.utn.frc.tup.p4.sokoban.entities.SokobanLevelEntity;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Builds the wire views of levels and attempt states from the persisted rows.
 */
@SuppressWarnings("PMD.CommentSize")
final class SokobanViews {

    /** Maximum points granted for solved gates. */
    private static final int GATES_POINTS = 70;

    /** Points granted for putting the box on the goal. */
    private static final int SOLVED_POINTS = 30;

    private SokobanViews() {
    }

    static CellDto cell(Cell cell) {
        return new CellDto(cell.row(), cell.col());
    }

    static SokobanLevelResponse level(LoadedLevel loaded) {
        SokobanLevelEntity level = loaded.level();
        List<GateResponse> gates = loaded.gates().stream().map(entity -> gate(entity)).toList();
        return new SokobanLevelResponse(level.getId(), level.getChallengeId(), level.getGridWidth(),
                level.getGridHeight(), walls(level), cell(loaded.playerStart()), cell(loaded.boxStart()),
                cell(new Cell(level.getGoalRow(), level.getGoalCol())), gates, level.getUpdatedAt());
    }

    static PublicLevelResponse publicLevel(LoadedLevel loaded) {
        SokobanLevelEntity level = loaded.level();
        List<PublicGateResponse> gates = loaded.gates().stream()
                .map(gate -> new PublicGateResponse(gate.getId(), gate.getRowIndex(), gate.getColIndex(),
                        gate.getTopic(), gate.getDescription()))
                .toList();
        return new PublicLevelResponse(level.getChallengeId(), level.getGridWidth(), level.getGridHeight(),
                walls(level), cell(loaded.playerStart()), cell(loaded.boxStart()),
                cell(new Cell(level.getGoalRow(), level.getGoalCol())), gates);
    }

    static AttemptStateResponse state(SokobanAttemptStateEntity state, LoadedLevel loaded) {
        Set<UUID> unlocked = SokobanJson.gateIds(state.getUnlockedGateIds());
        int total = loaded.gates().size();
        int resolved = (int) loaded.gates().stream().filter(gate -> unlocked.contains(gate.getId())).count();
        return new AttemptStateResponse(state.getChallengeId(),
                cell(new Cell(state.getPlayerRow(), state.getPlayerCol())), state.getPlayerDir(),
                cell(new Cell(state.getBoxRow(), state.getBoxCol())), List.copyOf(unlocked), resolved, total,
                state.isSolved(), score(resolved, total, state.isSolved()), state.getStartedAt(),
                state.getCompletedAt(), null);
    }

    static BlockedGateResponse blocked(SokobanGateEntity gate) {
        return new BlockedGateResponse(gate.getId(), gate.getTopic(), gate.getDescription());
    }

    /**
     * Informative score: {@code round(resolved / total * 70) + (solved ? 30 : 0)}. A level without gates grants
     * the gates part once solved, since there is nothing left to resolve. Not connected to any grading flow.
     * @param resolved how many gates are solved
     * @param total how many gates the level has
     * @param solved whether the box is on the goal
     * @return the informative score between 0 and 100
     */
    static int score(int resolved, int total, boolean solved) {
        int gatesPart;
        if (total == 0) {
            gatesPart = solved ? GATES_POINTS : 0;
        } else {
            gatesPart = (int) Math.round((double) resolved / total * GATES_POINTS);
        }
        return gatesPart + (solved ? SOLVED_POINTS : 0);
    }

    private static List<CellDto> walls(SokobanLevelEntity level) {
        return SokobanJson.cells(level.getWalls()).stream().map(SokobanViews::cell).toList();
    }

    private static GateResponse gate(SokobanGateEntity gate) {
        List<GateCheckDto> checks = SokobanJson.checks(gate.getChecks()).stream()
                .map(check -> checkDto(check))
                .toList();
        return new GateResponse(gate.getId(), gate.getRowIndex(), gate.getColIndex(), gate.getTopic(),
                gate.getDescription(), checks);
    }

    private static GateCheckDto checkDto(GateCheck check) {
        return new GateCheckDto(check.pattern(), check.missingMessage());
    }
}
