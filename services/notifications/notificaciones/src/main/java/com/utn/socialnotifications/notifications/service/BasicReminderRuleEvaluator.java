package com.utn.socialnotifications.notifications.service;

import com.utn.socialnotifications.notifications.integration.profile.StudentAccountStatus;
import com.utn.socialnotifications.notifications.model.ReminderEventType;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Basic implementation of {@link ReminderRuleEvaluator}.
 * <p>
 * Serves as an interim component for T04 before detailed time-window
 * rules (24h/48h) are implemented in T05.
 * </p>
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class BasicReminderRuleEvaluator implements ReminderRuleEvaluator {

    @Override
    public List<ReminderEventType> evaluate(final StudentAccountStatus status) {
        if (status == null) {
            return List.of();
        }

        final List<ReminderEventType> events = new ArrayList<>();

        if (!status.profileCompleted()) {
            events.add(ReminderEventType.INCOMPLETE_PROFILE);
        }

        if (status.tourCompletedAt() == null && status.firstLoginAt() != null) {
            events.add(ReminderEventType.PENDING_TOUR);
        }

        return events;
    }
}
