package com.utn.socialnotifications.chat.channel;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Nightly reconciliation of the course rooms with the academic roster (HU3/29, T03).
 *
 * <p>The listeners of the courses topic keep the rooms current as events arrive; this pass catches what an
 * event missed. {@code app.chat.course-rooms.reconcile-enabled=false} turns it off.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class CourseRoomReconciliationJob {

    /** Totals of each pass and the failures that escaped it. */
    private static final Logger LOG = LoggerFactory.getLogger(CourseRoomReconciliationJob.class);

    /** The pass itself. */
    private final CourseRoomReconciler reconciler;

    /** Whether the job runs. */
    private final boolean enabled;

    /**
     * Creates the job.
     *
     * @param courseRoomReconciler the pass.
     * @param reconcileEnabled whether the job runs.
     */
    public CourseRoomReconciliationJob(final CourseRoomReconciler courseRoomReconciler,
                                       @Value("${app.chat.course-rooms.reconcile-enabled:true}")
                                       final boolean reconcileEnabled) {
        this.reconciler = courseRoomReconciler;
        this.enabled = reconcileEnabled;
    }

    /**
     * Runs the nightly pass.
     */
    @Scheduled(cron = "${app.chat.course-rooms.reconcile-cron:0 30 3 * * *}")
    public void nightly() {
        if (!enabled) {
            return;
        }
        try {
            final CourseRoomReconciliationReport report = reconciler.reconcile(false);
            LOG.info("Course room reconciliation: processed={}, created={}, realigned={}, skipped={}, failed={}",
                    report.processed(), report.created(), report.realigned(), report.skipped(), report.failed());
        } catch (RuntimeException failure) {
            LOG.error("Course room reconciliation aborted", failure);
        }
    }
}
