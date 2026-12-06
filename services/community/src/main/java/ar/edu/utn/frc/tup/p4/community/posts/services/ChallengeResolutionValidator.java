package ar.edu.utn.frc.tup.p4.community.posts.services;

import ar.edu.utn.frc.tup.p4.community.challenges.repositories.ChallengeClosureJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeClientPort;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.community.integration.challenges.ChallengeSummary;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Validates challenge resolution posts per catalog state and closures (D18).
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ChallengeResolutionValidator {

    /** Closure event types that allow resolution publishing: only a completed attempt. */
    private static final List<String> VALID_CLOSURE_EVENT_TYPES = List.of("CHALLENGE_COMPLETED");

    /** Remote challenge catalog client port. */
    private final ChallengeClientPort challengeClientPort;

    /** Repository for attempt closure verification. */
    private final ChallengeClosureJpaRepository closureRepository;

    /**
     * Creates the validator.
     *
     * @param pChallengeClientPort remote catalog port
     * @param pClosureRepository closure repository
     */
    @Autowired
    public ChallengeResolutionValidator(
            final ChallengeClientPort pChallengeClientPort,
            final ChallengeClosureJpaRepository pClosureRepository) {
        this.challengeClientPort = pChallengeClientPort;
        this.closureRepository = pClosureRepository;
    }

    /**
     * Validates whether a user can publish a challenge resolution post.
     *
     * @param challengeId target challenge identifier
     * @param cohortId target cohort identifier
     * @param userId publishing user identifier
     * @param organizationId caller organization
     * @param role effective user community role
     */
    public void validateResolutionPublication(
            final UUID challengeId,
            final UUID cohortId,
            final UUID userId,
            final UUID organizationId,
            final CommunityRole role) {
        if (challengeId == null) {
            throw CommunityException.validationFailed(
                    "El campo challenge_id es obligatorio para resoluciones");
        }
        if (organizationId == null) {
            throw CommunityException.notFound("Resource not found");
        }

        final ChallengeSummary challenge = challengeClientPort.findChallengeById(challengeId)
                .orElseThrow(() -> CommunityException.challengeNotFound(
                        "El desafio especificado no existe en el catalogo"));

        if (!ChallengeStatus.PUBLISHED.equals(challenge.status())) {
            throw CommunityException.challengeNotPublished(
                    "El desafio no se encuentra en estado PUBLISHED");
        }

        if (isStaffOrTeacher(role)) {
            return;
        }

        final boolean hasCompletedAttempt = closureRepository
                .existsByUserIdAndChallengeIdAndCohortIdAndOrganizationIdAndSourceEventTypeIn(
                        userId, challengeId, cohortId, organizationId, VALID_CLOSURE_EVENT_TYPES);
        if (hasCompletedAttempt) {
            return;
        }

        throw CommunityException.resolutionNotAllowedYet(
                "El alumno no ha cerrado su intento del desafio");
    }

    private boolean isStaffOrTeacher(final CommunityRole role) {
        return role == CommunityRole.ADMIN
                || role == CommunityRole.GESTOR
                || role == CommunityRole.PROFESSOR
                || role == CommunityRole.PROFESSOR_READ_ONLY;
    }
}
