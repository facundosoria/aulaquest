package com.utn.socialnotifications.notifications.service;

import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.integration.profile.PerfilStatusProvider;
import com.utn.socialnotifications.notifications.integration.profile.StudentAccountStatus;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.NotificationContent;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.ReminderEventType;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import com.utn.socialnotifications.notifications.repository.ReminderDispatchLogRepository;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled job that evaluates pending onboarding and profile reminders
 * for active students and dispatches in-app notifications idempotently.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public final class ReminderScheduler {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ReminderScheduler.class);

    /** Provider for active students' account status. */
    private final PerfilStatusProvider perfilStatusProvider;

    /** Evaluator for reminder rules. */
    private final ReminderRuleEvaluator reminderRuleEvaluator;

    /** Repository for tracking dispatched reminders (idempotency). */
    private final ReminderDispatchLogRepository reminderDispatchLogRepository;

    /** Catalog-backed template engine for in-app notifications. */
    private final NotificationTemplateEngine templateEngine;

    /** Repository for persisting in-app notifications. */
    private final NotificationRepository notificationRepository;

    /** In-app notification delivery channel. */
    private final InAppChannel inAppChannel;

    /**
     * Constructs the reminder scheduler with required dependencies.
     *
     * @param statusProvider provider for student statuses.
     * @param ruleEvaluator evaluator for reminder rules.
     * @param dispatchLogRepository repository for idempotency tracking.
     * @param engine engine for resolving approved notification templates.
     * @param notifications repository for notifications.
     * @param inApp delivery channel for in-app notifications.
     */
    public ReminderScheduler(final PerfilStatusProvider statusProvider,
                              final ReminderRuleEvaluator ruleEvaluator,
                              final ReminderDispatchLogRepository dispatchLogRepository,
                              final NotificationTemplateEngine engine,
                              final NotificationRepository notifications,
                              final InAppChannel inApp) {
        this.perfilStatusProvider = statusProvider;
        this.reminderRuleEvaluator = ruleEvaluator;
        this.reminderDispatchLogRepository = dispatchLogRepository;
        this.templateEngine = engine;
        this.notificationRepository = notifications;
        this.inAppChannel = inApp;
    }

    /**
     * Executes the daily reminder job during off-peak hours.
     */
    @Scheduled(cron = "${app.scheduler.reminder-cron:0 0 4 * * *}")
    public void runReminderJob() {
        LOGGER.info("Starting scheduled reminder job");
        final List<StudentAccountStatus> students;
        try {
            students = perfilStatusProvider.findActiveStudentsStatus();
        } catch (Exception ex) {
            LOGGER.error("Failed to retrieve active students from provider", ex);
            return;
        }

        if (students == null || students.isEmpty()) {
            LOGGER.info("No active students found to evaluate");
            return;
        }

        int reviewedCount = 0;
        int dispatchedCount = 0;
        int errorCount = 0;

        for (final StudentAccountStatus student : students) {
            reviewedCount++;
            try {
                dispatchedCount += processStudent(student);
            } catch (Exception ex) {
                errorCount++;
                LOGGER.error("Error processing reminders for student id: {}",
                        student != null ? student.studentId() : "null", ex);
            }
        }

        LOGGER.info("Reminder job finished: reviewed={}, dispatched={}, errors={}",
                reviewedCount, dispatchedCount, errorCount);
    }

    /**
     * Evaluates and dispatches pending reminders for a single student.
     *
     * @param student student account status.
     * @return number of notifications dispatched.
     */
    private int processStudent(final StudentAccountStatus student) {
        if (student == null || student.studentId() == null) {
            return 0;
        }

        final List<ReminderEventType> events = reminderRuleEvaluator.evaluate(student);
        if (events == null || events.isEmpty()) {
            return 0;
        }

        int count = 0;
        for (final ReminderEventType eventType : events) {
            if (dispatchReminder(student, eventType)) {
                count++;
            }
        }

        return count;
    }

    /**
     * Dispatches a single reminder notification if not previously dispatched.
     *
     * @param student target student, with the organization it belongs to.
     * @param eventType reminder event type.
     * @return true if notification was dispatched, false if skipped.
     */
    private boolean dispatchReminder(final StudentAccountStatus student, final ReminderEventType eventType) {
        final UUID studentId = student.studentId();
        if (reminderDispatchLogRepository.existsByStudentIdAndEventType(studentId, eventType)) {
            LOGGER.debug("Reminder {} already dispatched for student {}, skipping",
                    eventType, studentId);
            return false;
        }

        final RenderedNotification rendered = templateEngine.render(eventType.name(), Map.of());
        final String title = rendered.templateFound() ? rendered.title() : eventType.name();
        final String body = rendered.templateFound() ? rendered.body() : eventType.name();
        final Notification notification = Notification.forOwner(
                UUID.randomUUID(),
                UUID.randomUUID(),
                eventType.name(),
                new NotificationOwner(studentId, student.organizationId()),
                new NotificationContent(title, body, null),
                Instant.now()
        );

        notificationRepository.save(notification);
        inAppChannel.send(notification);
        reminderDispatchLogRepository.register(studentId, eventType);
        LOGGER.info("Dispatched {} reminder for student {}", eventType, studentId);
        return true;
    }
}
