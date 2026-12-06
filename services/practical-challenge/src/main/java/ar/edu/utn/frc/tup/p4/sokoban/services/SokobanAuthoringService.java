package ar.edu.utn.frc.tup.p4.sokoban.services;

import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.sokoban.domain.Cell;
import ar.edu.utn.frc.tup.p4.sokoban.domain.GateDefinition;
import ar.edu.utn.frc.tup.p4.sokoban.domain.LevelDefinition;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.SokobanLevelRequest;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.SokobanLevelResponse;
import ar.edu.utn.frc.tup.p4.sokoban.entities.SokobanGateEntity;
import ar.edu.utn.frc.tup.p4.sokoban.entities.SokobanLevelEntity;
import ar.edu.utn.frc.tup.p4.sokoban.exceptions.SokobanError;
import ar.edu.utn.frc.tup.p4.sokoban.exceptions.SokobanException;
import ar.edu.utn.frc.tup.p4.sokoban.repositories.SokobanAttemptStateRepository;
import ar.edu.utn.frc.tup.p4.sokoban.repositories.SokobanGateRepository;
import ar.edu.utn.frc.tup.p4.sokoban.repositories.SokobanLevelRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Level authoring for the professor who created the challenge.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class SokobanAuthoringService {

    /** Challenge catalog. */
    private final PracticalChallengeJpaRepository challenges;

    /** Who may see and who may edit the challenge. */
    private final ChallengeAccessPolicy challengeAccess;

    /** Levels. */
    private final SokobanLevelRepository levels;

    /** Gates. */
    private final SokobanGateRepository gates;

    /** Student states, discarded when the level is replaced. */
    private final SokobanAttemptStateRepository states;

    /** Organization ownership checks for the challenge root. */
    private OrganizationAccess organizationAccess;

    /**
     * Wires organization checks without changing direct unit-test construction.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Creates or completely replaces the level of a challenge.
     * Replacing it discards the gates and the progress of every student, because their positions and unlocked
     * gates refer to the previous layout.
     * @param challengeId the challenge identifier
     * @param callerId the authenticated professor
     * @param request the complete level
     * @return the stored level, including the patterns
     */
    @Transactional
    public SokobanLevelResponse replace(String challengeId, String callerId, SokobanLevelRequest request) {
        requireEdit(challengeId, callerId);
        LevelDefinition definition = SokobanLevelValidator.validate(request);
        Instant now = Instant.now();
        SokobanLevelEntity level = levels.findByChallengeId(challengeId)
                .orElseGet(() -> SokobanLevelEntity.forChallenge(challengeId));
        if (level.getCreatedAt() == null) {
            level.setCreatedAt(now);
        }
        fill(level, definition, now);
        SokobanLevelEntity saved = levels.saveAndFlush(level);
        gates.deleteByLevelId(saved.getId());
        states.deleteByChallengeId(challengeId);
        List<SokobanGateEntity> stored = gates.saveAll(
                definition.gates().stream().map(gate -> toEntity(saved, gate)).toList());
        return SokobanViews.level(new LoadedLevel(saved, sorted(stored)));
    }

    /**
     * Reads the complete level, patterns included.
     * @param challengeId the challenge identifier
     * @param callerId the authenticated professor
     * @return the stored level
     */
    @Transactional(readOnly = true)
    public SokobanLevelResponse read(String challengeId, String callerId) {
        requireView(challengeId, callerId);
        SokobanLevelEntity level = levels.findByChallengeId(challengeId)
                .orElseThrow(() -> new SokobanException(SokobanError.LEVEL_NOT_CONFIGURED,
                        "The challenge " + challengeId + " has no Sokoban level configured"));
        return SokobanViews.level(new LoadedLevel(level,
                gates.findByLevelIdOrderByRowIndexAscColIndexAsc(level.getId())));
    }

    /**
     * Checks that the caller may see the challenge before reading its level.
     * @param challengeId the challenge identifier
     * @param callerId the authenticated professor
     */
    private void requireView(String challengeId, String callerId) {
        challengeAccess.requireView(loadChallenge(challengeId), callerId);
    }

    private void requireEdit(String challengeId, String callerId) {
        challengeAccess.requireEdit(loadChallenge(challengeId), callerId);
    }

    private PracticalChallengeEntity loadChallenge(String challengeId) {
        return challenges.findById(challengeId)
                .orElseThrow(() -> missingChallenge(challengeId));
    }

    private RuntimeException missingChallenge(String challengeId) {
        if (organizationAccess != null && organizationAccess.isMultiOrgMode()) {
            return new ResourceNotFoundException();
        }
        return new SokobanException(SokobanError.CHALLENGE_NOT_FOUND,
                "The challenge " + challengeId + " does not exist");
    }

    private static void fill(SokobanLevelEntity level, LevelDefinition definition, Instant now) {
        level.setGridWidth((short) definition.width());
        level.setGridHeight((short) definition.height());
        level.setWalls(SokobanJson.write(definition.walls()));
        level.setPlayerStartRow((short) definition.playerStart().row());
        level.setPlayerStartCol((short) definition.playerStart().col());
        level.setBoxStartRow((short) definition.boxStart().row());
        level.setBoxStartCol((short) definition.boxStart().col());
        level.setGoalRow((short) definition.goal().row());
        level.setGoalCol((short) definition.goal().col());
        level.setUpdatedAt(now);
    }

    private static SokobanGateEntity toEntity(SokobanLevelEntity level, GateDefinition definition) {
        Cell cell = definition.cell();
        SokobanGateEntity gate = SokobanGateEntity.forLevel(level.getId());
        gate.setRowIndex((short) cell.row());
        gate.setColIndex((short) cell.col());
        gate.setTopic(definition.topic());
        gate.setDescription(definition.description());
        gate.setChecks(SokobanJson.write(definition.checks()));
        return gate;
    }

    private static List<SokobanGateEntity> sorted(List<SokobanGateEntity> stored) {
        return stored.stream()
                .sorted((left, right) -> left.getRowIndex() != right.getRowIndex()
                        ? Short.compare(left.getRowIndex(), right.getRowIndex())
                        : Short.compare(left.getColIndex(), right.getColIndex()))
                .toList();
    }
}
