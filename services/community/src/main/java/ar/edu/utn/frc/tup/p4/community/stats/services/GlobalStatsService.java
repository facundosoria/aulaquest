package ar.edu.utn.frc.tup.p4.community.stats.services;

import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import ar.edu.utn.frc.tup.p4.community.stats.domain.GlobalActivity;
import ar.edu.utn.frc.tup.p4.community.stats.dtos.GlobalStatsResponse;
import ar.edu.utn.frc.tup.p4.community.stats.repositories.CohortStatsRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Builds the global community activity indicators for the administration dashboard.
 * Only platform staff (ADMIN and GESTOR) may read them, scoped to their organization.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class GlobalStatsService {

    /** Status of a regular answer. */
    static final String STATUS_OK = "OK";

    /** Status of an organization without visible posts. */
    static final String STATUS_NO_DATA = "NO_DATA";

    /** Window that defines active participants and active cohorts. */
    private static final Duration ACTIVE_WINDOW = Duration.ofDays(7);

    /** Stats repository. */
    private final CohortStatsRepository statsRepository;

    /** Organization policy to resolve caller organization. */
    private final OrganizationPolicy organizationPolicy;

    /** Clock of the figures. */
    private final Clock clock;

    /**
     * Production constructor, on the system clock.
     *
     * @param pStatsRepository stats repository
     * @param pOrganizationPolicy organization policy
     */
    @Autowired
    public GlobalStatsService(final CohortStatsRepository pStatsRepository,
                              final OrganizationPolicy pOrganizationPolicy) {
        this(pStatsRepository, pOrganizationPolicy, Clock.systemUTC());
    }

    /**
     * Constructor with an explicit clock, for tests.
     *
     * @param pStatsRepository stats repository
     * @param pOrganizationPolicy organization policy
     * @param pClock clock of the figures
     */
    public GlobalStatsService(final CohortStatsRepository pStatsRepository,
                              final OrganizationPolicy pOrganizationPolicy,
                              final Clock pClock) {
        this.statsRepository = pStatsRepository;
        this.organizationPolicy = pOrganizationPolicy;
        this.clock = pClock;
    }

    /**
     * Reads global activity indicators across all cohorts of the caller's organization.
     *
     * @param caller authenticated caller
     * @return global activity indicators, with {@code null} when no data is available
     */
    public GlobalStatsResponse globalStats(final GatewayPrincipal caller) {
        if (caller == null || !caller.isPerson() || caller.userId() == null) {
            throw CommunityException.accessDenied("A user identity is required");
        }
        if (!caller.roles().contains("ADMIN") && !caller.roles().contains("GESTOR")) {
            throw CommunityException.accessDenied("Se requiere rol ADMIN o GESTOR para consultar estadisticas globales");
        }

        final UUID organizationId = organizationPolicy.forPerson(caller);
        final Instant now = clock.instant();
        final GlobalActivity activity = statsRepository.globalActivity(organizationId, now.minus(ACTIVE_WINDOW));

        if (activity.posts() == 0) {
            return new GlobalStatsResponse(STATUS_NO_DATA, now, null, null, null, null, null, null, null, null);
        }

        return new GlobalStatsResponse(STATUS_OK, now,
                activity.posts(),
                activity.questions(),
                activity.questionsUnanswered(),
                activity.answers(),
                activity.answersValidatedByTeacher(),
                activity.openReports(),
                activity.activeParticipants7d(),
                activity.cohortsWithActivity7d());
    }
}
