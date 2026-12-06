package com.utn.socialnotifications.bienestar.service;

import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.chat.course.service.CourseProjectionService;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Refreshes the stored lives ceiling of the wellbeing signals from Courses.
 *
 * <p>It is used when a cohort parameter changes and as a periodic reconciliation for global changes
 * or missed events. The source is the effective PAR-12 of each course; no global fallback is used.</p>
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.DoNotUseThreads"})
public class WellbeingLivesMaxRefreshService {

    /** Default concurrency limit for parallel course refreshes. */
    private static final int DEFAULT_CONCURRENCY = 8;

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WellbeingLivesMaxRefreshService.class);

    /** Effective ceilings. */
    private final WellbeingLivesLimitService livesLimitService;

    /** Signal updates. */
    private final WellbeingSignalService signalService;

    /** Active signals. */
    private final WellbeingSignalsRepository signalsRepository;

    /** Course projections. */
    private final CourseProjectionService courseProjectionService;

    /** Clock. */
    private final Clock clock;

    /** Concurrency executor. */
    private final Executor executor;

    /**
     * Creates the service with default concurrency.
     *
     * @param livesLimit effective ceilings.
     * @param signals signal updates.
     * @param repository active signals.
     * @param courseProjections course projections.
     * @param serviceClock clock.
     */
    @Autowired
    public WellbeingLivesMaxRefreshService(final WellbeingLivesLimitService livesLimit,
                                           final WellbeingSignalService signals,
                                           final WellbeingSignalsRepository repository,
                                           final CourseProjectionService courseProjections,
                                           final Clock serviceClock) {
        this(livesLimit, signals, repository, courseProjections, serviceClock, defaultExecutor());
    }

    /**
     * Creates the service with a custom executor.
     *
     * @param livesLimit effective ceilings.
     * @param signals signal updates.
     * @param repository active signals.
     * @param courseProjections course projections.
     * @param serviceClock clock.
     * @param refreshExecutor concurrency executor.
     */
    public WellbeingLivesMaxRefreshService(final WellbeingLivesLimitService livesLimit,
                                           final WellbeingSignalService signals,
                                           final WellbeingSignalsRepository repository,
                                           final CourseProjectionService courseProjections,
                                           final Clock serviceClock,
                                           final Executor refreshExecutor) {
        this.livesLimitService = Objects.requireNonNull(livesLimit, "livesLimit must not be null");
        this.signalService = Objects.requireNonNull(signals, "signals must not be null");
        this.signalsRepository = Objects.requireNonNull(repository, "repository must not be null");
        this.courseProjectionService = Objects.requireNonNull(courseProjections,
                "courseProjections must not be null");
        this.clock = Objects.requireNonNull(serviceClock, "serviceClock must not be null");
        this.executor = Objects.requireNonNull(refreshExecutor, "refreshExecutor must not be null");
    }

    /**
     * Refreshes every active signal of one course.
     *
     * @param courseId course identifier.
     * @param organizationId organization that owns the course.
     * @return true when the effective maximum was available.
     */
    public boolean refreshCourse(final UUID courseId, final UUID organizationId) {
        Objects.requireNonNull(courseId, "courseId must not be null");
        Objects.requireNonNull(organizationId, "organizationId must not be null");
        livesLimitService.invalidate(courseId, organizationId);
        final Optional<Integer> max = livesLimitService.maxLives(courseId, organizationId);
        if (max.isEmpty()) {
            LOGGER.warn("Could not refresh the lives ceiling of course {}: Courses did not answer",
                    courseId);
            return false;
        }
        final int updated = signalService.refreshLivesMaxForCourse(courseId, max.get(), clock.instant());
        if (updated > 0) {
            LOGGER.info("Refreshed the lives ceiling of {} wellbeing pairs in course {}", updated, courseId);
        }
        return true;
    }

    /**
     * Refreshes every active course with at least one wellbeing signal.
     *
     * @return number of courses whose ceiling could be read.
     */
    public int refreshAll() {
        final List<UUID> courseIds = signalsRepository.findDistinctActiveCourseIds();
        if (courseIds.isEmpty()) {
            LOGGER.info("Refreshed the lives ceiling of 0 courses");
            return 0;
        }
        final AtomicInteger refreshedCount = new AtomicInteger(0);
        final CompletableFuture<?>[] futures = courseIds.stream()
                .map(courseId -> CompletableFuture.runAsync(() -> {
                    try {
                        if (refreshSingleCourse(courseId)) {
                            refreshedCount.incrementAndGet();
                        }
                    } catch (Exception ex) {
                        LOGGER.warn("Unexpected error refreshing course {}: {}", courseId, ex.getMessage());
                    }
                }, executor))
                .toArray(CompletableFuture<?>[]::new);

        CompletableFuture.allOf(futures).join();
        final int refreshed = refreshedCount.get();
        LOGGER.info("Refreshed the lives ceiling of {} courses", refreshed);
        return refreshed;
    }

    /**
     * Refreshes a single course, isolating any failure to avoid stopping batch execution.
     *
     * @param courseId course identifier.
     * @return true when the course was refreshed successfully.
     */
    private boolean refreshSingleCourse(final UUID courseId) {
        try {
            final Optional<UUID> organization = courseProjectionService.ownerOf(courseId);
            if (organization.isEmpty()) {
                LOGGER.warn("Could not refresh the lives ceiling of course {}: "
                        + "the course is not projected", courseId);
                return false;
            }
            return refreshCourse(courseId, organization.get());
        } catch (Exception unavailable) {
            LOGGER.warn("Could not refresh the lives ceiling of course {}: {}", courseId,
                    unavailable.getMessage());
            return false;
        }
    }

    /**
     * Creates a bounded executor for background refresh tasks.
     *
     * @return daemon thread pool executor.
     */
    private static Executor defaultExecutor() {
        return Executors.newFixedThreadPool(DEFAULT_CONCURRENCY, runnable -> {
            final Thread thread = Executors.defaultThreadFactory().newThread(runnable);
            thread.setName("wellbeing-lives-refresh");
            thread.setDaemon(true);
            return thread;
        });
    }
}
