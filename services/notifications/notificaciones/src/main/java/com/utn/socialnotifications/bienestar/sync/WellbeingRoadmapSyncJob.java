package com.utn.socialnotifications.bienestar.sync;

import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;

/**
 * Polls Roadmap for the health of every active student, course by course.
 *
 * <p>Roadmap only exposes an individual endpoint, so the job issues one call per active pair and
 * hands each course to {@link WellbeingRoadmapSyncService}. Every stored signal enqueues a deferred
 * recalculation, so the score catches up on the next dispatcher pass. It stays off unless
 * {@code app.bienestar.roadmap-sync.enabled} is true. A 401 or 403 means the service scope
 * {@code roadmap.health.read} is not enabled in the Gateway yet: the run stops and the next
 * schedule tries again.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class WellbeingRoadmapSyncJob {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WellbeingRoadmapSyncJob.class);

    /** Signals store. */
    private final WellbeingSignalsRepository signalsRepository;

    /** Course state. */
    private final CourseProjectionRepository courseProjectionRepository;

    /** Course sync. */
    private final WellbeingRoadmapSyncService syncService;

    /** Whether the polling runs. */
    private final boolean enabled;

    /**
     * Creates the job.
     *
     * @param signals signals store.
     * @param courseProjections course state.
     * @param sync course sync.
     * @param syncEnabled whether the polling runs.
     */
    public WellbeingRoadmapSyncJob(
            final WellbeingSignalsRepository signals,
            final CourseProjectionRepository courseProjections,
            final WellbeingRoadmapSyncService sync,
            @Value("${app.bienestar.roadmap-sync.enabled:false}") final boolean syncEnabled) {
        this.signalsRepository = signals;
        this.courseProjectionRepository = courseProjections;
        this.syncService = sync;
        this.enabled = syncEnabled;
    }

    /**
     * Syncs every running course.
     */
    @Scheduled(cron = "${app.bienestar.roadmap-sync.cron:0 0 3 * * *}")
    public void sync() {
        if (!enabled) {
            return;
        }
        for (final Map.Entry<UUID, Set<UUID>> course : activeStudentsByCourse().entrySet()) {
            final Optional<UUID> organization = runningOrganization(course.getKey());
            if (organization.isEmpty()) {
                continue;
            }
            try {
                final WellbeingRoadmapSyncService.SyncResult result =
                        syncService.syncCourse(course.getKey(), organization.get(),
                                course.getValue());
                LOGGER.debug("Roadmap health synced for course {}: {} stored, {} failed", course.getKey(),
                        result.synced(), result.failed());
            } catch (HttpStatusCodeException refused) {
                LOGGER.warn("Roadmap refused the health request ({}): is the roadmap.health.read scope "
                        + "enabled in the Gateway? Stopping this run.", refused.getStatusCode());
                return;
            }
        }
    }

    private Map<UUID, Set<UUID>> activeStudentsByCourse() {
        final Map<UUID, Set<UUID>> students = new LinkedHashMap<>();
        for (final WellbeingSignals signals : signalsRepository.findByActiveTrue()) {
            students.computeIfAbsent(signals.getCourseId(), key -> new HashSet<>())
                    .add(signals.getStudentId());
        }
        return students;
    }

    /**
     * Resolves the organization of a course that is still running. A course without projection has no
     * known owner, so no organization-scoped token can be requested for it and it is skipped.
     *
     * @param courseId course identifier.
     * @return the organization of the course, or empty when the course is not projected or not running.
     */
    private Optional<UUID> runningOrganization(final UUID courseId) {
        final CourseProjection projection = courseProjectionRepository.findById(courseId).orElse(null);
        if (projection == null) {
            LOGGER.warn("Skipping the Roadmap health sync of course {}: the course is not projected", courseId);
            return Optional.empty();
        }
        return projection.getStatus().isActive() ? Optional.of(projection.getOrganizationId()) : Optional.empty();
    }
}
