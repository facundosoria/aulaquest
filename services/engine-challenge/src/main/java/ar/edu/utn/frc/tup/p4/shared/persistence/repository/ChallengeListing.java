package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;

/**
 * One row of the challenge list: the identity and its current version,
 * read in the same query.
 *
 * @param challenge stable identity and lifecycle
 * @param currentVersion academic snapshot the identity points to
 */
public record ChallengeListing(ChallengeEntity challenge, ChallengeVersionEntity currentVersion) {
}
