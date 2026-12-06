package ar.edu.utn.frc.tup.p4.community.stats.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.stats.domain.UserParticipation;
import ar.edu.utn.frc.tup.p4.community.stats.dtos.UserParticipationResponse;
import ar.edu.utn.frc.tup.p4.community.stats.repositories.CohortStatsRepository;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Builds the participation of one user in a cohort. Anyone who belongs to the cohort reads their own;
 * reading another user is a staff action, with the same permission as the stats and the moderation audit.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class UserParticipationService {

    /** Status of every answer: zero activity is a real answer. */
    static final String STATUS_OK = "OK";

    /** Message when the caller is not a member of the cohort. */
    private static final String MEMBER_MESSAGE = "Cohort membership is required";

    /** Community repository, to answer 404 for an unknown cohort. */
    private final CohortCommunityJpaRepository communities;

    /** Cohort access guard. */
    private final CohortAccessGuard accessGuard;

    /** Stats repository. */
    private final CohortStatsRepository statsRepository;

    /** Clock of the figures. */
    private final Clock clock;

    /**
     * Production constructor, on the system clock.
     *
     * @param pCommunities community repository
     * @param pAccessGuard cohort access guard
     * @param pStatsRepository stats repository
     */
    @Autowired
    public UserParticipationService(final CohortCommunityJpaRepository pCommunities,
                                    final CohortAccessGuard pAccessGuard,
                                    final CohortStatsRepository pStatsRepository) {
        this(pCommunities, pAccessGuard, pStatsRepository, Clock.systemUTC());
    }

    /**
     * Constructor with an explicit clock, for tests.
     *
     * @param pCommunities community repository
     * @param pAccessGuard cohort access guard
     * @param pStatsRepository stats repository
     * @param pClock clock of the figures
     */
    public UserParticipationService(final CohortCommunityJpaRepository pCommunities,
                                    final CohortAccessGuard pAccessGuard,
                                    final CohortStatsRepository pStatsRepository, final Clock pClock) {
        this.communities = pCommunities;
        this.accessGuard = pAccessGuard;
        this.statsRepository = pStatsRepository;
        this.clock = pClock;
    }

    /**
     * Reads the participation of a user. A {@code userId} equal to the caller's is the caller's own.
     *
     * @param cohortId cohort to measure
     * @param userId user to measure
     * @param caller authenticated caller
     * @return the participation counters
     */
    public UserParticipationResponse forUser(final UUID cohortId, final UUID userId, final GatewayPrincipal caller) {
        requireCommunity(cohortId);
        if (caller != null && Objects.equals(userId, caller.userId())) {
            accessGuard.requireMember(cohortId, caller, MEMBER_MESSAGE);
        } else {
            accessGuard.require(cohortId, caller, CohortPermission.VIEW_AUDIT);
        }
        return read(cohortId, userId);
    }

    /**
     * Reads the participation of the caller.
     *
     * @param cohortId cohort to measure
     * @param caller authenticated caller
     * @return the participation counters of the caller
     */
    public UserParticipationResponse forCaller(final UUID cohortId, final GatewayPrincipal caller) {
        requireCommunity(cohortId);
        accessGuard.requireMember(cohortId, caller, MEMBER_MESSAGE);
        return read(cohortId, caller.userId());
    }

    private void requireCommunity(final UUID cohortId) {
        if (communities.findByCohortId(cohortId).isEmpty()) {
            throw CommunityException.notFound("Comunidad no encontrada");
        }
    }

    private UserParticipationResponse read(final UUID cohortId, final UUID userId) {
        final UserParticipation counts = statsRepository.participation(cohortId, userId);
        return new UserParticipationResponse(cohortId, userId, STATUS_OK, clock.instant(), counts.questions(),
                counts.answers(), counts.acceptedAnswers(), counts.teacherValidatedAnswers());
    }
}
