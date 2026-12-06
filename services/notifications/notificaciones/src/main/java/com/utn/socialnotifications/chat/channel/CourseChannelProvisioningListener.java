package com.utn.socialnotifications.chat.channel;

import com.utn.socialnotifications.chat.course.event.CourseProjectionChangedEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Provisions the group channel when the course projection changes (HU3/1, T01).
 *
 * <p>It listens to the internal hook the projection publishes, not to Kafka: the chat module
 * consumes {@code courses.lifecycle} once. After the initial backfill is off, every real activation
 * or roster change fires the hook and this listener brings the channel in step. A rolled-back
 * projection update never provisions, because it runs only after commit.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class CourseChannelProvisioningListener {

    /** Provisioning use case. */
    private final CourseChannelProvisioningService provisioning;

    /**
     * Creates the listener.
     *
     * @param provisioningService provisioning use case.
     */
    public CourseChannelProvisioningListener(final CourseChannelProvisioningService provisioningService) {
        this.provisioning = provisioningService;
    }

    /**
     * Brings the affected course's group channel in step with the committed projection.
     *
     * @param event the projection change that was committed.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onProjectionChanged(final CourseProjectionChangedEvent event) {
        provisioning.provision(event.courseId());
    }
}
