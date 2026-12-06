package ar.edu.utn.frc.tup.p4.jobs;

import ar.edu.utn.frc.tup.p4.clients.ActiveCalibration;
import ar.edu.utn.frc.tup.p4.clients.ActiveCalibrationClient;
import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CalibrationProjectionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Periodically reconciles the calibration projection with LLM Evaluation, so a
 * lost or out-of-order event does not leave a cohort stuck in PENDING. The
 * first run also works as the backfill of cohorts that already use AI.
 */
@Component
// The mock client always answers "no calibration": reconciling against it would
// move every APPROVED cohort back to PENDING, so the job only runs with the gateway.
@ConditionalOnProperty(name = "app.llm.active-calibration-client",
        havingValue = "gateway", matchIfMissing = true)
@SuppressWarnings("PMD.CommentSize")
public class CalibrationReconcileJob {

    /** Records failures without stopping the rest of the pass. */
    private static final Logger LOG = LoggerFactory.getLogger(CalibrationReconcileJob.class);

    /**
     * Minimum interval in minutes allowed by specification (>= 30 min) to prevent aggressive polling.
     * Enforced in code so that external configuration cannot lower it below this limit.
     */
    public static final long MIN_ALLOWED_INTERVAL_MINUTES = 30L;

    /**
     * Default minimum minutes between checks for the same cohort.
     * With a 15-minute cron schedule, this yields a nominal rate of at most 2 requests per hour
     * (1 check every 30 minutes).
     */
    public static final long DEFAULT_MIN_INTERVAL_MINUTES = 30L;

    /** Repository to query cohorts pending calibration reconciliation. */
    private final CourseCohortRepository cohortRepository;

    /** Reads the calibration in force from LLM Evaluation. */
    private final ActiveCalibrationClient activeCalibrationClient;

    /** Corrects the projection. */
    private final CalibrationProjectionService projection;

    /** Whether the job is switched on. */
    private final boolean enabled;

    /** Maximum number of cohorts checked per pass. */
    private final int batchSize;

    /** Minimum interval between calibration checks for the same cohort. */
    private final Duration minInterval;

    /** Prevents two passes from overlapping in the same instance. */
    private final AtomicBoolean running = new AtomicBoolean();

    /**
     * Creates the job.
     *
     * @param repository cohort persistence
     * @param calibrationClient reads the active calibration from LLM Evaluation
     * @param calibrationProjection corrects the projected status
     * @param jobEnabled whether the periodic pass runs
     * @param maxCohorts maximum cohorts checked per pass
     * @param minIntervalMinutes minimum minutes between checks for the same cohort
     */
    @Autowired
    public CalibrationReconcileJob(CourseCohortRepository repository,
                                   ActiveCalibrationClient calibrationClient,
                                   CalibrationProjectionService calibrationProjection,
                                   @Value("${app.calibration-reconcile.enabled:true}") boolean jobEnabled,
                                   @Value("${app.calibration-reconcile.batch-size:200}") int maxCohorts,
                                   @Value("${app.calibration-reconcile.min-interval-minutes:30}") long minIntervalMinutes) {
        this.cohortRepository = repository;
        this.activeCalibrationClient = calibrationClient;
        this.projection = calibrationProjection;
        this.enabled = jobEnabled;
        this.batchSize = Math.max(1, maxCohorts);
        this.minInterval = Duration.ofMinutes(Math.max(MIN_ALLOWED_INTERVAL_MINUTES, minIntervalMinutes));
    }

    /**
     * Creates the job with the default 30-minute interval.
     *
     * @param repository cohort persistence
     * @param calibrationClient reads the active calibration from LLM Evaluation
     * @param calibrationProjection corrects the projected status
     * @param jobEnabled whether the periodic pass runs
     * @param maxCohorts maximum cohorts checked per pass
     */
    public CalibrationReconcileJob(CourseCohortRepository repository,
                                   ActiveCalibrationClient calibrationClient,
                                   CalibrationProjectionService calibrationProjection,
                                   boolean jobEnabled,
                                   int maxCohorts) {
        this(repository, calibrationClient, calibrationProjection, jobEnabled, maxCohorts, DEFAULT_MIN_INTERVAL_MINUTES);
    }

    /** Runs one reconciliation pass; a failing cohort is logged and the rest still run. */
    @Scheduled(cron = "${app.calibration-reconcile.cron:0 */15 * * * *}")
    public void run() {
        if (!enabled || !running.compareAndSet(false, true)) {
            return;
        }
        try {
            reconcileAll();
        } finally {
            running.set(false);
        }
    }

    private void reconcileAll() {
        Instant checkedBefore = Instant.now().minus(minInterval);
        UUID afterId = null;
        List<CourseCohort> batch;
        do {
            batch = cohortRepository.findForCalibrationReconcileAfter(
                    CohortStatus.ARCHIVED, CalibrationStatus.PENDING, checkedBefore,
                    afterId, PageRequest.of(0, batchSize));
            batch.forEach(this::reconcile);
            if (!batch.isEmpty()) {
                afterId = batch.get(batch.size() - 1).getId();
            }
        } while (batch.size() == batchSize);
    }

    /** Runs the backfill pass in the background as soon as the application is ready. */
    @Async
    @EventListener(ApplicationReadyEvent.class)
    public void runOnStartup() {
        run();
    }

    private void reconcile(CourseCohort cohort) {
        try {
            Instant observedAt = Instant.now();
            Optional<ActiveCalibration> active = activeCalibrationClient.findActive(
                    cohort.getId(), cohort.getOrganizationId());
            projection.reconcile(cohort.getId(), active, observedAt);
        } catch (RuntimeException exception) {
            LOG.warn("Could not reconcile the calibration of cohort {}", cohort.getId(), exception);
        }
    }
}
