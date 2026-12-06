package ar.edu.utn.frc.tup.p4.community.stats.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.stats.domain.CohortActivity;
import ar.edu.utn.frc.tup.p4.community.stats.dtos.CohortStatsResponse;
import ar.edu.utn.frc.tup.p4.community.stats.repositories.CohortStatsRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Builds the activity indicators of a cohort for its dashboard. Only staff of
 * the cohort (teachers, read-only teachers, managers and admins) may read them,
 * through the same permission as the moderation audit.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CohortStatsService {

    /** Status of a regular answer. */
    static final String STATUS_OK = "OK";

    /** Status of a community without visible posts. */
    static final String STATUS_NO_DATA = "NO_DATA";

    /** Status of an answer whose median was withheld for lack of questions. */
    static final String STATUS_INSUFFICIENT_SAMPLE = "INSUFFICIENT_SAMPLE";

    /** Percentage 0-100 scaled by 10 so that it rounds to one decimal. */
    private static final double PCT_SCALE = 1000.0;

    /** Undoes the one-decimal scaling of the percentage. */
    private static final double PCT_DECIMALS = 10.0;

    /** Window that makes a participant active. */
    private static final Duration ACTIVE_WINDOW = Duration.ofDays(7);

    /** Community repository, to answer 404 for an unknown cohort. */
    private final CohortCommunityJpaRepository communities;

    /** Cohort access guard. */
    private final CohortAccessGuard accessGuard;

    /** Stats repository. */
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
    public CohortStatsService(final CohortCommunityJpaRepository pCommunities,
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
    public CohortStatsService(final CohortCommunityJpaRepository pCommunities,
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
     * Reads the indicators of one cohort. The role is a call to tpi-course, so it is resolved with no
     * transaction open; the indicators are one statement, which reads a consistent snapshot by itself.
     *
     * @param cohortId cohort to measure
     * @param caller authenticated caller
     * @return the indicators, with {@code null} where a value cannot be computed
     */
    public CohortStatsResponse stats(final UUID cohortId, final GatewayPrincipal caller) {
        if (communities.findByCohortId(cohortId).isEmpty()) {
            throw CommunityException.notFound("Comunidad no encontrada");
        }
        accessGuard.require(cohortId, caller, CohortPermission.VIEW_AUDIT);

        final Instant now = clock.instant();
        final CohortActivity activity = statsRepository.activity(cohortId, now.minus(ACTIVE_WINDOW));
        if (activity.posts() == 0) {
            return new CohortStatsResponse(cohortId, STATUS_NO_DATA, now, null, null, null, null, null, null, null);
        }
        final boolean withheld = activity.medianFirstResponseSeconds() != null
                && activity.answeredQuestions() < minSample;
        return new CohortStatsResponse(cohortId, withheld ? STATUS_INSUFFICIENT_SAMPLE : STATUS_OK, now,
                activity.posts(), activity.unansweredQuestions(), activity.answersValidatedByTeacher(),
                activity.openReports(), activity.activeParticipants(),
                withheld ? null : activity.medianFirstResponseSeconds(), resolvedPct(activity));
    }

    private static Double resolvedPct(final CohortActivity activity) {
        final long questions = activity.answeredQuestions() + activity.unansweredQuestions();
        if (questions == 0) {
            return null;
        }
        return Math.round(PCT_SCALE * activity.resolvedQuestions() / questions) / PCT_DECIMALS;
    }
}
