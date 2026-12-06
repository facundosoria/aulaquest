package ar.edu.utn.frc.tup.p4.sokoban.services;

import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.sokoban.entities.SokobanGateEntity;
import ar.edu.utn.frc.tup.p4.sokoban.entities.SokobanLevelEntity;
import ar.edu.utn.frc.tup.p4.sokoban.exceptions.SokobanError;
import ar.edu.utn.frc.tup.p4.sokoban.exceptions.SokobanException;
import ar.edu.utn.frc.tup.p4.sokoban.repositories.SokobanGateRepository;
import ar.edu.utn.frc.tup.p4.sokoban.repositories.SokobanLevelRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Loads the level of a challenge for the game, distinguishing a missing challenge from a missing level.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
class SokobanLevelLoader {

    /** Challenge catalog, only used to tell whether the challenge exists. */
    private final PracticalChallengeJpaRepository challenges;

    /** Levels. */
    private final SokobanLevelRepository levels;

    /** Gates. */
    private final SokobanGateRepository gates;

    /** Organization checks for the challenge that owns this level. */
    private OrganizationAccess organizationAccess;

    /**
     * Wires organization checks while preserving isolated unit construction.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Loads the configured level of a challenge.
     * @param challengeId the challenge identifier
     * @return the level with its gates
     */
    LoadedLevel require(String challengeId) {
        PracticalChallengeEntity challenge = challenges.findById(challengeId).orElse(null);
        if (challenge == null) {
            if (organizationAccess != null && organizationAccess.isMultiOrgMode()) {
                throw new ResourceNotFoundException();
            }
            throw new SokobanException(SokobanError.CHALLENGE_NOT_FOUND,
                    "The challenge " + challengeId + " does not exist");
        }
        if (organizationAccess != null) {
            organizationAccess.requireChallenge(challenge);
        }
        SokobanLevelEntity level = levels.findByChallengeId(challengeId)
                .orElseThrow(() -> new SokobanException(SokobanError.LEVEL_NOT_CONFIGURED,
                        "The challenge " + challengeId + " has no Sokoban level configured"));
        List<SokobanGateEntity> levelGates = gates.findByLevelIdOrderByRowIndexAscColIndexAsc(level.getId());
        return new LoadedLevel(level, levelGates);
    }
}
