package com.utn.socialnotifications.notifications.service;

import com.utn.socialnotifications.notifications.integration.profile.StudentAccountStatus;
import com.utn.socialnotifications.notifications.model.ReminderEventType;
import com.utn.socialnotifications.notifications.repository.ReminderDispatchLogRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

/**
 * Domain service that evaluates business eligibility rules and time windows
 * (24h for incomplete profile, 48h for pending tour) to determine which
 * reminder notifications must be dispatched.
 */
@Service
@Primary
@SuppressWarnings("PMD.CommentSize")
public final class ReminderEligibilityEvaluator implements ReminderRuleEvaluator {

    /** Hours after first login before sending an incomplete profile reminder. */
    static final long PROFILE_WINDOW_HOURS = 24L;

    /** Hours after first login before sending a pending tour reminder. */
    static final long TOUR_WINDOW_HOURS = 48L;

    /** Repository for checking existing dispatches. */
    private final ReminderDispatchLogRepository reminderDispatchLogRepository;

    /** Clock provider for testable temporal evaluations. */
    private final Clock clock;

    /**
     * Constructs the evaluator with required dependencies.
     *
     * @param dispatchLogRepository repository for checking previously dispatched reminders.
     * @param clockProvider clock provider for getting current time.
     */
    public ReminderEligibilityEvaluator(final ReminderDispatchLogRepository dispatchLogRepository,
                                       final Clock clockProvider) {
        this.reminderDispatchLogRepository = Objects.requireNonNull(
                dispatchLogRepository, "dispatchLogRepository must not be null");
        this.clock = Objects.requireNonNull(clockProvider, "clockProvider must not be null");
    }

    @Override
    public List<ReminderEventType> evaluate(final StudentAccountStatus status) {
        if (status == null || status.studentId() == null || status.firstLoginAt() == null) {
            return List.of();
        }

        final Instant now = clock.instant();
        final List<ReminderEventType> eligibleEvents = new ArrayList<>();

        if (!status.profileCompleted()) {
            final Instant profileEligibleThreshold = status.firstLoginAt().plus(PROFILE_WINDOW_HOURS, ChronoUnit.HOURS);
            if (!now.isBefore(profileEligibleThreshold)
                    && !reminderDispatchLogRepository.existsByStudentIdAndEventType(
                            status.studentId(), ReminderEventType.INCOMPLETE_PROFILE)) {
                eligibleEvents.add(ReminderEventType.INCOMPLETE_PROFILE);
            }
        }

        if (status.tourCompletedAt() == null) {
            final Instant tourEligibleThreshold = status.firstLoginAt().plus(TOUR_WINDOW_HOURS, ChronoUnit.HOURS);
            if (!now.isBefore(tourEligibleThreshold)
                    && !reminderDispatchLogRepository.existsByStudentIdAndEventType(
                            status.studentId(), ReminderEventType.PENDING_TOUR)) {
                eligibleEvents.add(ReminderEventType.PENDING_TOUR);
            }
        }

        return eligibleEvents;
    }
}
