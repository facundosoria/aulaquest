package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.reporting.entities.CohortStudentId;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntFunction;

// Risk is recomputed only once both projections have caught up: a batch is
// a slice of history, so evaluating it against "now" raised false alerts.
// The students changed meanwhile wait in pendingRisk. Both scheduled methods
// share one lock (LOCK_NAME), which is what keeps them from overlapping, in
// this replica or in another one; synchronized only guards the shared maps.
/**
 * Runs the cohort read model projector every few minutes and refreshes the
 * risk of every course periodically (#305). Each batch is its own
 * transaction; an event that keeps failing is isolated and skipped.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReadModelProjectionJob {

    /** Lock shared by the projection and the risk refresh, across replicas. */
    static final String LOCK_NAME = "readModelProjection";

    /** Batch size used while looking for the event that keeps failing. */
    private static final int ISOLATED_BATCH_SIZE = 1;

    /** The projector, called through its transactional proxy. */
    private final ReadModelProjector readModelProjector;

    /** Settings of the projection. */
    private final ReadModelProjectionProperties properties;

    /** Failures in a row of the T03 challenge projection. */
    private final ProjectionRetryState challengeRetry =
            new ProjectionRetryState(ReadModelProjectorImpl.PROJECTOR_NAME);

    /** Failures in a row of the T02 roster projection. */
    private final ProjectionRetryState rosterRetry =
            new ProjectionRetryState(ReadModelProjectorImpl.ROSTER_PROJECTOR_NAME);

    /** Students to re-evaluate; true when they were never evaluated. */
    private final Map<CohortStudentId, Boolean> pendingRisk = new LinkedHashMap<>();

    /** Failed risk recomputations in a row, per student. */
    private final Map<CohortStudentId, Integer> riskFailures = new HashMap<>();

    /**
     * Projects the pending batches, up to the per-run limit, and recomputes the
     * risk of the changed students once both projections have caught up.
     */
    @Scheduled(
            initialDelayString = "${reporting.projection.initial-delay-ms:15000}",
            fixedDelayString = "${reporting.projection.fixed-delay-ms:60000}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "PT15M")
    public synchronized void run() {
        if (!properties.isEnabled()) {
            return;
        }
        catchUp(OffsetDateTime.now(ZoneOffset.UTC));
    }

    // Whether the model is behind is read from the checkpoints, not from what
    // this replica remembers: the last run may have been another replica's.
    // So the refresh first catches up itself, and gives up while events
    // remain. A student another replica left pending is covered by the
    // course refresh, and evaluated again there on its next run.
    /**
     * Recomputes the risk of every course: without new events this is what
     * moves an inactive student to YELLOW or RED. Skipped while catching up.
     */
    @Scheduled(
            initialDelayString = "${reporting.projection.risk-refresh-ms:3600000}",
            fixedDelayString = "${reporting.projection.risk-refresh-ms:3600000}")
    @SchedulerLock(name = LOCK_NAME, lockAtMostFor = "PT15M")
    public synchronized void refreshRisk() {
        if (!properties.isEnabled()) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (!catchUp(now)) {
            log.info("Periodic risk refresh skipped: the read model is still catching up");
            return;
        }
        List<String> courses;
        try {
            courses = readModelProjector.coursesWithReadModel();
        } catch (RuntimeException failure) {
            log.error("Periodic risk refresh could not list the courses", failure);
            return;
        }
        int refreshed = 0;
        for (String courseId : courses) {
            try {
                readModelProjector.recomputeCourseRisk(courseId, now);
                refreshed++;
            } catch (RuntimeException failure) {
                log.error("Periodic risk refresh of course {} failed", courseId, failure);
            }
        }
        log.info("Periodic risk refresh done for {} of {} courses", refreshed, courses.size());
    }

    /**
     * Projects the pending batches of both projections, up to the per-run
     * limit, and recomputes the risk of the changed students once both caught up.
     *
     * @param now instant of the run
     * @return true when both projections have caught up
     */
    private boolean catchUp(OffsetDateTime now) {
        boolean rosterDrained = !properties.isT02RosterEnabled()
                || drain(rosterRetry, size -> readModelProjector.projectRosterBatch(now, size), now);
        boolean challengesDrained =
                drain(challengeRetry, size -> readModelProjector.projectChallengeBatch(now, size), now);
        boolean caughtUp = rosterDrained && challengesDrained;
        if (caughtUp) {
            recomputePendingRisk(now);
        }
        return caughtUp;
    }

    /**
     * Projects batches until the queue is drained or the per-run limit hits.
     *
     * @param retry failures in a row of this projection
     * @param projection projects one batch of the given size
     * @param now instant of the run
     * @return true when the projection has caught up
     */
    private boolean drain(ProjectionRetryState retry, IntFunction<ProjectionBatchResult> projection,
            OffsetDateTime now) {
        int projectedEvents = 0;
        for (int batch = 0; batch < properties.getMaxBatchesPerRun(); batch++) {
            ProjectionBatchResult result;
            try {
                result = projection.apply(retry.isIsolating() ? ISOLATED_BATCH_SIZE : properties.getBatchSize());
            } catch (RuntimeException failure) {
                handleFailure(retry, now, failure);
                return false;
            }
            retry.recordSuccess();
            projectedEvents += result.projectedEvents();
            result.changedStudents().forEach(
                    (student, firstEvaluation) -> pendingRisk.merge(student, firstEvaluation, Boolean::logicalOr));
            endIsolationPastFailedBatch(retry, result);
            if (!result.hasMore()) {
                logProjected(retry, projectedEvents);
                if (retry.isIsolating()) {
                    log.info("Projection {} caught up one event at a time, back to full batches",
                            retry.getProjector());
                    retry.reset();
                }
                return true;
            }
        }
        logProjected(retry, projectedEvents);
        return false;
    }

    // The failing event, if any, was inside the batch that failed: at most
    // batchSize events after the checkpoint. Once that many pass one at a
    // time it is behind us, so a transient failure (e.g. the database down
    // for a while) does not leave the catch-up at one event per transaction.
    /**
     * Back to full batches once the failed batch passed one at a time.
     *
     * @param retry failures in a row of this projection
     * @param result the batch just projected
     */
    private void endIsolationPastFailedBatch(ProjectionRetryState retry, ProjectionBatchResult result) {
        if (retry.isIsolating()
                && retry.recordIsolatedEvents(result.projectedEvents()) >= properties.getBatchSize()) {
            log.info("Projection {} passed {} events one at a time without failing, back to full batches",
                    retry.getProjector(), retry.getIsolatedEvents());
            retry.reset();
        }
    }

    /**
     * Logs the events a projection read in this run, if any.
     *
     * @param retry failures in a row of this projection
     * @param projectedEvents events projected in this run
     */
    private void logProjected(ProjectionRetryState retry, int projectedEvents) {
        if (projectedEvents > 0) {
            log.info("Projection {} read {} ingested events", retry.getProjector(), projectedEvents);
        }
    }

    /**
     * Handles a failed batch: retry it, then isolate the failing event, then
     * skip it, each step after maxConsecutiveFailures failures in a row.
     *
     * @param retry failures in a row of this projection
     * @param now instant of the run
     * @param failure what failed
     */
    private void handleFailure(ProjectionRetryState retry, OffsetDateTime now, RuntimeException failure) {
        int failures = retry.recordFailure();
        if (failures < properties.getMaxConsecutiveFailures()) {
            log.error("Projection {} failed ({} in a row), retrying on the next run",
                    retry.getProjector(), failures, failure);
            return;
        }
        if (!retry.isIsolating()) {
            log.error("Projection {} failed {} times in a row, reading one event at a time to find the failing one",
                    retry.getProjector(), failures, failure);
            retry.startIsolating();
            return;
        }
        try {
            Optional<String> skipped = readModelProjector.skipNextEvent(retry.getProjector(), now);
            log.warn("Projection {} skipped eventId={} after {} failed attempts",
                    retry.getProjector(), skipped.orElse("none"), failures, failure);
            retry.reset();
        } catch (RuntimeException skipFailure) {
            log.error("Projection {} could not skip its failing event", retry.getProjector(), skipFailure);
        }
    }

    /**
     * Recomputes the risk of the students changed since their last evaluation,
     * each in its own transaction, and drops one that keeps failing.
     *
     * @param now instant of the evaluation
     */
    private void recomputePendingRisk(OffsetDateTime now) {
        Iterator<Map.Entry<CohortStudentId, Boolean>> pending = pendingRisk.entrySet().iterator();
        while (pending.hasNext()) {
            Map.Entry<CohortStudentId, Boolean> entry = pending.next();
            CohortStudentId student = entry.getKey();
            try {
                readModelProjector.recomputeStudentRisk(student, entry.getValue(), now);
                pending.remove();
                riskFailures.remove(student);
            } catch (RuntimeException failure) {
                int failures = riskFailures.merge(student, 1, Integer::sum);
                if (failures < properties.getMaxConsecutiveFailures()) {
                    log.error("Risk recomputation of student {} in course {} failed, retrying on the next run",
                            student.getStudentId(), student.getCourseId(), failure);
                } else {
                    log.warn("Risk recomputation of student {} in course {} dropped after {} failures",
                            student.getStudentId(), student.getCourseId(), failures, failure);
                    pending.remove();
                    riskFailures.remove(student);
                }
            }
        }
    }
}
