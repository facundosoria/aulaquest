package ar.edu.utn.frc.tup.p4.sokoban.services;

import ar.edu.utn.frc.tup.p4.sokoban.domain.Cell;
import ar.edu.utn.frc.tup.p4.sokoban.domain.Direction;
import ar.edu.utn.frc.tup.p4.sokoban.domain.GateCheck;
import ar.edu.utn.frc.tup.p4.sokoban.domain.GateCodeValidator;
import ar.edu.utn.frc.tup.p4.sokoban.domain.MoveResult;
import ar.edu.utn.frc.tup.p4.sokoban.domain.MovementEngine;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.AttemptStateResponse;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.GateAttemptRequest;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.GateAttemptResponse;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.MoveRequest;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.PublicLevelResponse;
import ar.edu.utn.frc.tup.p4.sokoban.entities.SokobanAttemptStateEntity;
import ar.edu.utn.frc.tup.p4.sokoban.entities.SokobanGateEntity;
import ar.edu.utn.frc.tup.p4.sokoban.exceptions.SokobanError;
import ar.edu.utn.frc.tup.p4.sokoban.exceptions.SokobanException;
import ar.edu.utn.frc.tup.p4.sokoban.repositories.SokobanAttemptStateRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The Sokoban game from the student side. The server is the authority: it decides every move and revalidates
 * which gate a snippet refers to, so nothing the client reports about positions is trusted.
 *
 * <p>Scope: this subsystem is isolated. It does not use Sandbox, Motor or any LLM, and the score it exposes is
 * not stored in any evaluation table.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SokobanGameService {

    /** Largest accepted snippet, in characters. */
    static final int MAX_CODE_LENGTH = 10_000;

    /** Time budget to evaluate all the patterns of one gate attempt. */
    private static final Duration PATTERN_BUDGET = Duration.ofMillis(250);

    /** Loads the level of a challenge. */
    private final SokobanLevelLoader loader;

    /** Per-student states. */
    private final SokobanAttemptStateRepository states;

    /**
     * Returns the level without patterns nor missing messages.
     * @param challengeId the challenge identifier
     * @return the public level
     */
    @Transactional(readOnly = true)
    public PublicLevelResponse publicLevel(String challengeId) {
        return SokobanViews.publicLevel(loader.require(challengeId));
    }

    /**
     * Creates the initial state if the student has none, and returns the existing one untouched otherwise.
     * Intentionally not transactional: a concurrent first start loses the insert race and then reads the winner.
     * @param challengeId the challenge identifier
     * @param studentId the student identifier
     * @return the state
     */
    public AttemptStateResponse start(String challengeId, String studentId) {
        LoadedLevel level = loader.require(challengeId);
        SokobanAttemptStateEntity state = states.findByChallengeIdAndStudentId(challengeId, studentId)
                .orElseGet(() -> create(level, challengeId, studentId));
        return SokobanViews.state(state, level);
    }

    /**
     * Returns the current state.
     * @param challengeId the challenge identifier
     * @param studentId the student identifier
     * @return the state
     */
    @Transactional(readOnly = true)
    public AttemptStateResponse state(String challengeId, String studentId) {
        LoadedLevel level = loader.require(challengeId);
        return SokobanViews.state(existing(challengeId, studentId), level);
    }

    /**
     * Applies one step. A wall, an invalid push or a locked gate are legitimate game states, not errors; in the
     * last case the blocking gate is returned so that the client can open its snippet.
     * Once the box is on the goal the attempt is frozen and further moves change nothing, until it is reset.
     * @param challengeId the challenge identifier
     * @param studentId the student identifier
     * @param request the requested direction
     * @return the resulting state
     */
    @Transactional
    public AttemptStateResponse move(String challengeId, String studentId, MoveRequest request) {
        Direction direction = direction(request == null ? null : request.direction());
        LoadedLevel level = loader.require(challengeId);
        SokobanAttemptStateEntity state = locked(challengeId, studentId);
        if (state.isSolved()) {
            return SokobanViews.state(state, level);
        }
        MoveResult result = MovementEngine.move(level.board(), position(state), box(state),
                SokobanJson.gateIds(state.getUnlockedGateIds()), direction);
        apply(state, result, direction);
        AttemptStateResponse view = SokobanViews.state(states.save(state), level);
        if (result.blockingGateId() == null) {
            return view;
        }
        SokobanGateEntity gate = level.gate(result.blockingGateId()).orElseThrow();
        return view.blockedBy(SokobanViews.blocked(gate));
    }

    /**
     * Tries to open a gate with a snippet. When every pattern matches the gate is unlocked and the move that
     * landed on it is applied; otherwise nothing changes except the telemetry counter.
     * @param challengeId the challenge identifier
     * @param studentId the student identifier
     * @param gateId the gate the client says it is attempting
     * @param request the snippet and the direction towards the gate
     * @return whether the gate passed, what is missing if not, and the updated state if so
     */
    @Transactional
    public GateAttemptResponse attemptGate(String challengeId, String studentId, String gateId,
            GateAttemptRequest request) {
        Direction direction = direction(request == null ? null : request.direction());
        String code = request == null ? null : request.code();
        if (code != null && code.length() > MAX_CODE_LENGTH) {
            throw new SokobanException(SokobanError.INVALID_GATE_ATTEMPT,
                    "The code must have at most " + MAX_CODE_LENGTH + " characters");
        }
        LoadedLevel level = loader.require(challengeId);
        SokobanGateEntity gate = level.gate(parse(gateId)).orElseThrow(() -> gateNotFound(gateId));
        SokobanAttemptStateEntity state = locked(challengeId, studentId);
        Set<UUID> unlocked = SokobanJson.gateIds(state.getUnlockedGateIds());
        if (state.isSolved()) {
            return new GateAttemptResponse(unlocked.contains(gate.getId()), List.of(),
                    SokobanViews.state(state, level));
        }
        if (!position(state).step(direction).equals(LoadedLevel.gateCell(gate))) {
            throw new SokobanException(SokobanError.GATE_POSITION_MISMATCH,
                    "Moving " + direction.wireName() + " from the current position does not reach the gate");
        }
        if (!unlocked.contains(gate.getId())) {
            List<String> failed = GateCodeValidator.failedMessages(checks(gate), code, PATTERN_BUDGET);
            if (!failed.isEmpty()) {
                countFailure(state, gate);
                states.save(state);
                return new GateAttemptResponse(false, failed, null);
            }
            unlocked.add(gate.getId());
            state.setUnlockedGateIds(SokobanJson.write(unlocked));
        }
        MoveResult result = MovementEngine.move(level.board(), position(state), box(state), unlocked, direction);
        apply(state, result, direction);
        return new GateAttemptResponse(true, List.of(), SokobanViews.state(states.save(state), level));
    }

    /**
     * Returns the student to the initial layout: positions, locked gates and unsolved flag. The failed-attempt
     * telemetry is kept, since it describes the student effort and not the board.
     * @param challengeId the challenge identifier
     * @param studentId the student identifier
     * @return the reset state
     */
    @Transactional
    public AttemptStateResponse reset(String challengeId, String studentId) {
        LoadedLevel level = loader.require(challengeId);
        SokobanAttemptStateEntity state = locked(challengeId, studentId);
        initialize(state, level);
        return SokobanViews.state(states.save(state), level);
    }

    private SokobanAttemptStateEntity create(LoadedLevel level, String challengeId, String studentId) {
        SokobanAttemptStateEntity state = SokobanAttemptStateEntity.of(challengeId, studentId);
        initialize(state, level);
        state.setGateAttemptCounts("{}");
        state.setStartedAt(Instant.now());
        try {
            return states.saveAndFlush(state);
        } catch (DataIntegrityViolationException raced) {
            return states.findByChallengeIdAndStudentId(challengeId, studentId).orElseThrow(() -> raced);
        }
    }

    private static void initialize(SokobanAttemptStateEntity state, LoadedLevel level) {
        Cell player = level.playerStart();
        Cell box = level.boxStart();
        state.setPlayerRow((short) player.row());
        state.setPlayerCol((short) player.col());
        state.setPlayerDir(Direction.DOWN.wireName());
        state.setBoxRow((short) box.row());
        state.setBoxCol((short) box.col());
        state.setUnlockedGateIds("[]");
        state.setSolved(false);
        state.setCompletedAt(null);
    }

    private static void apply(SokobanAttemptStateEntity state, MoveResult result, Direction direction) {
        state.setPlayerRow((short) result.player().row());
        state.setPlayerCol((short) result.player().col());
        state.setBoxRow((short) result.box().row());
        state.setBoxCol((short) result.box().col());
        state.setPlayerDir(direction.wireName());
        if (result.solved() && !state.isSolved()) {
            state.setSolved(true);
            state.setCompletedAt(Instant.now());
        }
    }

    private static void countFailure(SokobanAttemptStateEntity state, SokobanGateEntity gate) {
        Map<String, Integer> counts = new TreeMap<>(SokobanJson.counts(state.getGateAttemptCounts()));
        counts.merge(gate.getId().toString(), 1, Integer::sum);
        state.setGateAttemptCounts(SokobanJson.write(counts));
    }

    private static List<GateCheck> checks(SokobanGateEntity gate) {
        return SokobanJson.checks(gate.getChecks());
    }

    private static Cell position(SokobanAttemptStateEntity state) {
        return new Cell(state.getPlayerRow(), state.getPlayerCol());
    }

    private static Cell box(SokobanAttemptStateEntity state) {
        return new Cell(state.getBoxRow(), state.getBoxCol());
    }

    private static Direction direction(String value) {
        return Direction.parse(value).orElseThrow(() -> new SokobanException(SokobanError.INVALID_MOVE,
                "The direction must be one of up, down, left or right"));
    }

    private static UUID parse(String gateId) {
        try {
            return UUID.fromString(gateId);
        } catch (IllegalArgumentException invalid) {
            throw new SokobanException(SokobanError.GATE_NOT_FOUND, "The gate " + gateId + " does not exist", invalid);
        }
    }

    private static SokobanException gateNotFound(String gateId) {
        return new SokobanException(SokobanError.GATE_NOT_FOUND, "The gate " + gateId + " does not exist");
    }

    private SokobanAttemptStateEntity existing(String challengeId, String studentId) {
        return states.findByChallengeIdAndStudentId(challengeId, studentId).orElseThrow(() -> notStarted());
    }

    private SokobanAttemptStateEntity locked(String challengeId, String studentId) {
        return states.findForUpdate(challengeId, studentId).orElseThrow(() -> notStarted());
    }

    private SokobanException notStarted() {
        return new SokobanException(SokobanError.ATTEMPT_NOT_STARTED, "The student has not started this challenge");
    }
}
