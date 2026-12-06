package ar.edu.utn.frc.tup.p4.community.stats.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.stats.domain.CohortSummaryData;
import ar.edu.utn.frc.tup.p4.community.stats.dtos.CohortSummaryResponse;
import ar.edu.utn.frc.tup.p4.community.stats.repositories.CohortStatsRepository;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Builds the public community summary visible to cohort members: posts,
 * participants and the three "About" card figures. It never exposes staff
 * counters (reports, teacher seal).
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CohortSummaryService {

    /** Window that makes a participant active, same as the staff stats. */
    private static final Duration ACTIVE_WINDOW = Duration.ofDays(7);

    /** Community repository, to answer 404 for an unknown cohort. */
    private final CohortCommunityJpaRepository communities;

    /** Cohort access guard, to verify membership. */
    private final CohortAccessGuard accessGuard;

    /** Stats repository for aggregated counters. */
    private final CohortStatsRepository statsRepository;

    /** Clock of the figures. */
    private final Clock clock;

    /** Answered questions needed before the median is shown. */
    private final long minSample;

    /**
     * Production constructor, on the system clock.
     *
     * @param pCommunities community repository
     * @param pAccessGuard cohort access guard
     * @param pStatsRepository stats repository
     * @param pMinSample answered questions needed before the median is shown
     */
    @Autowired
    public CohortSummaryService(final CohortCommunityJpaRepository pCommunities,
                                final CohortAccessGuard pAccessGuard,
                                final CohortStatsRepository pStatsRepository,
                                @Value("${app.stats.min-sample:5}") final long pMinSample) {
        this(pCommunities, pAccessGuard, pStatsRepository, Clock.systemUTC(), pMinSample);
    }

    /**
     * Constructor with an explicit clock, for tests.
     *
     * @param pCommunities community repository
     * @param pAccessGuard cohort access guard
     * @param pStatsRepository stats repository
     * @param pClock clock of the figures
     * @param pMinSample answered questions needed before the median is shown
     */
    public CohortSummaryService(final CohortCommunityJpaRepository pCommunities,
                                final CohortAccessGuard pAccessGuard,
                                final CohortStatsRepository pStatsRepository,
                                final Clock pClock,
                                final long pMinSample) {
        this.communities = pCommunities;
        this.accessGuard = pAccessGuard;
        this.statsRepository = pStatsRepository;
        this.clock = pClock;
        this.minSample = pMinSample;
    }

    /**
     * Reads the public summary of one cohort community. Any active member
     * of the cohort may read it (students, moderators, teachers, etc.).
     *
     * @param cohortId cohort to measure
     * @param caller authenticated caller
     * @return the summary; the median is null with no answered questions or fewer than the minimum sample
     */
    public CohortSummaryResponse summary(final UUID cohortId, final GatewayPrincipal caller) {
        if (communities.findByCohortId(cohortId).isEmpty()) {
            throw CommunityException.notFound("Comunidad no encontrada");
        }
        accessGuard.requireMember(cohortId, caller, "Cohort membership is required");

        final CohortSummaryData data = statsRepository.summary(cohortId, clock.instant().minus(ACTIVE_WINDOW));
        // Same rule as CohortStatsService: a median over too few answered questions is withheld.
        final Double median = data.answeredQuestions() < minSample ? null : data.medianFirstResponseSeconds();
        return new CohortSummaryResponse(cohortId, data.posts(), data.participants(),
                data.unansweredQuestions(), median, data.activeParticipants());
    }
}
