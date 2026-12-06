package com.utn.socialnotifications.notifications.service;

import com.utn.socialnotifications.notifications.integration.profile.StudentAccountStatus;
import com.utn.socialnotifications.notifications.model.ReminderEventType;
import java.util.List;

/**
 * Evaluates business rules to determine which reminder notifications
 * should be triggered for a student.
 */
public interface ReminderRuleEvaluator {

    /**
     * Evaluates the account status of a student and returns applicable reminder types.
     *
     * @param status the student account status to evaluate.
     * @return list of reminder event types that should be triggered.
     */
    List<ReminderEventType> evaluate(StudentAccountStatus status);
}
