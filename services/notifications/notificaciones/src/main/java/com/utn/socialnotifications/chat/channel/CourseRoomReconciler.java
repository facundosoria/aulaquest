package com.utn.socialnotifications.chat.channel;

import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Makes sure every active course has its mandatory group room, and that the room's members follow the
 * roster (HU3/29, T05 and the periodic half of T03).
 *
 * <p>It visits the courses one by one and delegates each to {@link CourseChannelProvisioningService},
 * which is idempotent, opens its own transaction and also aligns the members with the projected roster. So a
 * second run over the same data creates nothing, and one failing course cannot spoil the others: it is logged,
 * counted and the pass goes on. Only {@code ACTIVE} courses are visited; drafts, disabled and archived ones are
 * left as they are.</p>
 *
 * <p>There is no distributed lock. Two instances running together are safe because the room key is unique and
 * provisioning is idempotent; the loser counts a failure that the next pass clears.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CourseRoomReconciler {

    /** Audit trail of the failures and totals. */
    private static final Logger LOG = LoggerFactory.getLogger(CourseRoomReconciler.class);

    /** Longest failure reason kept in the report. */
    private static final int REASON_LENGTH = 200;

    /** Course projection. */
    private final CourseProjectionRepository courses;

    /** Group rooms. */
    private final ChatChannelRepository channels;

    /** Provisioning of one course. */
    private final CourseChannelProvisioningService provisioning;

    /**
     * Creates the reconciler.
     *
     * @param courseRepository course projection.
     * @param channelRepository group rooms.
     * @param provisioningService provisioning of one course.
     */
    public CourseRoomReconciler(final CourseProjectionRepository courseRepository,
                                final ChatChannelRepository channelRepository,
                                final CourseChannelProvisioningService provisioningService) {
        this.courses = courseRepository;
        this.channels = channelRepository;
        this.provisioning = provisioningService;
    }

    /**
     * Runs one pass over the active courses.
     *
     * @param dryRun when true nothing is written and the report says what a real run would do.
     * @return what the pass did.
     */
    public CourseRoomReconciliationReport reconcile(final boolean dryRun) {
        return reconcileCourses(dryRun, courses.findByStatus(CourseStatus.ACTIVE));
    }

    /**
     * Runs one pass over active courses owned by one organization.
     *
     * @param dryRun when true nothing is written and the report says what a real run would do.
     * @param organizationId trusted organization from the gateway.
     * @return what the pass did.
     */
    public CourseRoomReconciliationReport reconcile(final boolean dryRun, final UUID organizationId) {
        return reconcileCourses(dryRun, courses.findByStatusAndOrganizationId(CourseStatus.ACTIVE, organizationId));
    }

    private CourseRoomReconciliationReport reconcileCourses(final boolean dryRun,
                                                              final List<CourseProjection> activeCourses) {
        int processed = 0;
        int created = 0;
        int realigned = 0;
        int skipped = 0;
        final List<CourseRoomReconciliationReport.Failure> failures = new ArrayList<>();
        for (final CourseProjection course : activeCourses) {
            processed++;
            final UUID courseId = course.getCourseId();
            try {
                final boolean existed = channels.findByPairKey(ConversationKeys.group(courseId)).isPresent();
                final boolean aligned = existed && provisioning.isInSync(courseId);
                if (!dryRun) {
                    provisioning.provision(courseId);
                }
                if (!existed) {
                    created++;
                } else if (aligned) {
                    skipped++;
                } else {
                    realigned++;
                }
            } catch (RuntimeException failure) {
                final String reason = reasonOf(failure);
                LOG.warn("Course room reconciliation failed for course {}: {}", courseId, reason);
                failures.add(new CourseRoomReconciliationReport.Failure(courseId, reason));
            }
        }
        return new CourseRoomReconciliationReport(dryRun, processed, created, realigned, skipped, failures.size(),
                failures);
    }

    private static String reasonOf(final RuntimeException failure) {
        final String message = failure.getMessage();
        final String reason = failure.getClass().getSimpleName() + (message == null ? "" : ": " + message);
        return reason.length() <= REASON_LENGTH ? reason : reason.substring(0, REASON_LENGTH);
    }
}
