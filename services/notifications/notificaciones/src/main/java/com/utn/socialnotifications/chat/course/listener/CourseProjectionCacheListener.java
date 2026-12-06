package com.utn.socialnotifications.chat.course.listener;

import com.utn.socialnotifications.chat.course.event.CourseProjectionChangedEvent;
import com.utn.socialnotifications.chat.course.service.CourseEligibilityService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Clears the eligibility cache whenever the course projection changes (HU3/12, T08).
 *
 * <p>It reacts to {@link CourseProjectionChangedEvent} after the writing transaction commits, so a
 * rolled-back update never empties a cache that is still correct, and it calls the evicting method
 * on another bean so Spring's {@code @CacheEvict} interceptor applies.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class CourseProjectionCacheListener {

    /** Cached eligibility queries. */
    private final CourseEligibilityService eligibility;

    /**
     * Creates the listener.
     *
     * @param eligibilityService cached eligibility query.
     */
    public CourseProjectionCacheListener(final CourseEligibilityService eligibilityService) {
        this.eligibility = eligibilityService;
    }

    /**
     * Empties the active-courses cache after a projection change was committed.
     *
     * @param event the change that was committed.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onProjectionChanged(final CourseProjectionChangedEvent event) {
        eligibility.evictAll();
    }
}
