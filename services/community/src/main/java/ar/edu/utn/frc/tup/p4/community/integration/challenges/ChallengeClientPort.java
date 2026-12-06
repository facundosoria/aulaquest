package ar.edu.utn.frc.tup.p4.community.integration.challenges;

import java.util.Optional;
import java.util.UUID;

/**
 * Puerto hacia tpi-engine-challenge: catálogo de desafíos e intentos abiertos.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ChallengeClientPort {

    /**
     * Consulta el catálogo de desafíos en el motor.
     *
     * @param challengeId identificador del desafío
     * @return Optional con el desafío o vacío si responde 404
     */
    Optional<ChallengeSummary> findChallengeById(UUID challengeId);

    /**
     * Counts the attempts still open for one challenge in a course cohort (D18).
     *
     * @param organizationId organization that owns the cohort, sent as {@code organization_id}
     * @param cohortId course cohort id (the {@code courseId} of the Engine endpoint)
     * @param challengeId challenge whose open attempts are counted
     * @return the number of open attempts of the challenge in the cohort
     * @throws ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException 503 when Engine
     *     does not answer a valid count (timeout, 4xx, 5xx, token failure or malformed body)
     */
    long openAttemptCount(UUID organizationId, UUID cohortId, UUID challengeId);
}
