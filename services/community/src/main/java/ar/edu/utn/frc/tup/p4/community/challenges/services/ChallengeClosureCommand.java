package ar.edu.utn.frc.tup.p4.community.challenges.services;

import java.time.Instant;
import java.util.UUID;

/**
 * Closure data.
 * @param userId user
 * @param challengeId challenge
 * @param cohortId cohort
 * @param organizationId organization
 * @param closedAt timestamp
 * @param sourceEventType event type
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeClosureCommand(
        UUID userId,
        UUID challengeId,
        UUID cohortId,
        UUID organizationId,
        Instant closedAt,
        String sourceEventType) {
}
