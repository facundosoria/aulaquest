package com.utn.socialnotifications.bienestar.sync;

import com.utn.socialnotifications.bienestar.service.WellbeingSignalService;
import com.utn.socialnotifications.roadmap.health.RoadmapHealthClient;
import com.utn.socialnotifications.roadmap.health.RoadmapHealthException;
import com.utn.socialnotifications.roadmap.health.RoadmapHealthResponse;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;

/**
 * Pulls the Roadmap health snapshot of a course and stores its experience signal.
 *
 * <p>Only {@code xp.total} is consumed here. Mandatory availability comes from
 * {@code ROADMAP_MANDATORY_AVAILABILITY_CHANGED} and lives from Accounting, which are the owners of
 * those values. Using the health copy for progress or lives would race with those sources and, in
 * the progress case, would replace challenge counts with roadmap node counts.</p>
 *
 * <p>Roadmap does not compare students, so the course median and the percentile are derived from
 * the cohort (see {@link RoadmapXpComparison}). The value is the accumulated experience, not a
 * two-week window, because that is what the contract publishes.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class WellbeingRoadmapSyncService {

    /** Largest experience value accepted by the stored signal. */
    private static final int MAX_XP = Integer.MAX_VALUE;

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WellbeingRoadmapSyncService.class);

    /** Roadmap contract. */
    private final RoadmapHealthClient healthClient;

    /** Signal ingestion. */
    private final WellbeingSignalService signalService;

    /** Clock. */
    private final Clock clock;

    /** Smallest cohort that earns a percentile. */
    private final int minCohortForPercentile;

    /**
     * Creates the service.
     *
     * @param client Roadmap contract.
     * @param signals signal ingestion.
     * @param serviceClock clock.
     * @param minCohort smallest cohort that earns a percentile.
     */
    public WellbeingRoadmapSyncService(
            final RoadmapHealthClient client,
            final WellbeingSignalService signals,
            final Clock serviceClock,
            @Value("${app.bienestar.roadmap-sync.min-cohort-for-percentile:10}") final int minCohort) {
        this.healthClient = Objects.requireNonNull(client, "client must not be null");
        this.signalService = Objects.requireNonNull(signals, "signals must not be null");
        this.clock = Objects.requireNonNull(serviceClock, "serviceClock must not be null");
        this.minCohortForPercentile = minCohort;
    }

    /**
     * Syncs every given student of one course.
     *
     * <p>A student whose snapshot cannot be read is skipped and keeps the previous signals. An
     * authentication or authorization failure is systemic, so it stops the whole call instead of
     * repeating the same refusal for every student.</p>
     *
     * @param courseId course identifier.
     * @param organizationId organization that owns the course.
     * @param studentIds students to sync.
     * @return how many students were stored and how many could not be read.
     * @throws HttpStatusCodeException when Roadmap answers 401 or 403.
     */
    public SyncResult syncCourse(final UUID courseId, final UUID organizationId,
                                 final Collection<UUID> studentIds) {
        final Map<UUID, RoadmapHealthResponse> snapshots = new LinkedHashMap<>();
        int failed = 0;
        for (final UUID studentId : studentIds) {
            final RoadmapHealthResponse snapshot = read(courseId, organizationId, studentId);
            if (snapshot == null) {
                failed++;
            } else {
                snapshots.put(studentId, snapshot);
            }
        }
        store(courseId, snapshots);
        return new SyncResult(snapshots.size(), failed);
    }

    private RoadmapHealthResponse read(final UUID courseId, final UUID organizationId,
                                       final UUID studentId) {
        try {
            return healthClient.getHealth(courseId, organizationId, studentId);
        } catch (HttpStatusCodeException refused) {
            if (isAuthFailure(refused)) {
                throw refused;
            }
            LOGGER.warn("Roadmap health of student {} in course {} answered {}", studentId, courseId,
                    refused.getStatusCode());
        } catch (RoadmapHealthException | RestClientException unavailable) {
            LOGGER.warn("Roadmap health of student {} in course {} is unavailable: {}", studentId, courseId,
                    unavailable.getMessage());
        }
        return null;
    }

    private static boolean isAuthFailure(final HttpStatusCodeException exception) {
        final int status = exception.getStatusCode().value();
        return status == HttpStatus.UNAUTHORIZED.value() || status == HttpStatus.FORBIDDEN.value();
    }

    private void store(final UUID courseId, final Map<UUID, RoadmapHealthResponse> snapshots) {
        final Map<UUID, Integer> xpByStudent = new LinkedHashMap<>();
        snapshots.forEach((studentId, snapshot) -> {
            if (snapshot.xp() != null) {
                xpByStudent.put(studentId, clampXp(snapshot.xp().total()));
            }
        });
        final Map<UUID, RoadmapXpComparison.XpPosition> positions =
                RoadmapXpComparison.compare(xpByStudent, minCohortForPercentile);
        final Instant now = clock.instant();
        snapshots.forEach((studentId, snapshot) -> {
            final Instant at = snapshot.generatedAt() == null ? now : snapshot.generatedAt();
            storeXp(courseId, studentId, xpByStudent.get(studentId), positions.get(studentId), at);
        });
    }

    private void storeXp(final UUID courseId, final UUID studentId, final Integer xp,
                         final RoadmapXpComparison.XpPosition position, final Instant at) {
        if (xp == null || position == null) {
            return;
        }
        signalService.recordRankingSignal(studentId, courseId, xp, position.percentile(),
                position.median(), at);
    }

    private static int clampXp(final long xp) {
        return (int) Math.min(MAX_XP, Math.max(0L, xp));
    }

    /**
     * Outcome of syncing one course.
     *
     * @param synced students whose snapshot was stored.
     * @param failed students whose snapshot could not be read.
     */
    public record SyncResult(int synced, int failed) {
    }
}
