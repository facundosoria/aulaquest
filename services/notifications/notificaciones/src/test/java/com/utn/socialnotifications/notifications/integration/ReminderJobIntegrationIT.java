package com.utn.socialnotifications.notifications.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.ReminderEventType;
import com.utn.socialnotifications.notifications.model.StudentProfileStatus;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import com.utn.socialnotifications.notifications.repository.ReminderDispatchLogRepository;
import com.utn.socialnotifications.notifications.repository.StudentProfileStatusRepository;
import com.utn.socialnotifications.notifications.service.ReminderScheduler;
import com.utn.socialnotifications.support.Organizations;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * End-to-end integration test for the daily reminder job, validating real projection querying,
 * reminder rule evaluation, notification persistence, and non-duplication idempotency.
 */
@SpringBootTest
@Transactional
@DisplayName("T12 — Daily Reminder Job & Idempotency End-to-End Integration Test")
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor", "PMD.AvoidInstantiatingObjectsInLoops"})
class ReminderJobIntegrationIT {

    private final StudentProfileStatusRepository studentProfileStatusRepository;
    private final ReminderDispatchLogRepository reminderDispatchLogRepository;
    private final NotificationRepository notificationRepository;
    private final ReminderScheduler reminderScheduler;

    @Autowired
    ReminderJobIntegrationIT(final StudentProfileStatusRepository studentProfileRepo,
                            final ReminderDispatchLogRepository dispatchLogRepo,
                            final NotificationRepository notificationRepo,
                            final ReminderScheduler scheduler) {
        this.studentProfileStatusRepository = studentProfileRepo;
        this.reminderDispatchLogRepository = dispatchLogRepo;
        this.notificationRepository = notificationRepo;
        this.reminderScheduler = scheduler;
    }

    @BeforeEach
    void cleanState() {
        notificationRepository.deleteAll();
        reminderDispatchLogRepository.deleteAll();
        studentProfileStatusRepository.deleteAll();
    }

    @Test
    @DisplayName("GIVEN active students with various completion states WHEN daily job runs THEN only eligible reminders are persisted")
    void dailyJobProcessesEligibleStudentsFromRealProjection() {
        Instant now = Instant.now();

        // Student 1: 30h ago, incomplete profile, tour done -> Eligible for INCOMPLETE_PROFILE only
        UUID studentId1 = UUID.randomUUID();
        StudentProfileStatus student1 = new StudentProfileStatus(
                studentId1, Organizations.ORG_A, now.minus(Duration.ofHours(30)), false, now.minus(Duration.ofHours(28)), true, now);

        // Student 2: 50h ago, profile completed, tour pending -> Eligible for PENDING_TOUR only
        UUID studentId2 = UUID.randomUUID();
        StudentProfileStatus student2 = new StudentProfileStatus(
                studentId2, Organizations.ORG_A, now.minus(Duration.ofHours(50)), true, null, true, now);

        // Student 3: 55h ago, profile incomplete, tour pending -> Eligible for BOTH reminders
        UUID studentId3 = UUID.randomUUID();
        StudentProfileStatus student3 = new StudentProfileStatus(
                studentId3, Organizations.ORG_A, now.minus(Duration.ofHours(55)), false, null, true, now);

        // Student 4: 10h ago (<24h), profile incomplete, tour pending -> NOT eligible yet
        UUID studentId4 = UUID.randomUUID();
        StudentProfileStatus student4 = new StudentProfileStatus(
                studentId4, Organizations.ORG_A, now.minus(Duration.ofHours(10)), false, null, true, now);

        // Student 5: 50h ago, inactive account -> Excluded from active projection query (BR-03)
        UUID studentId5 = UUID.randomUUID();
        StudentProfileStatus student5 = new StudentProfileStatus(
                studentId5, Organizations.ORG_A, now.minus(Duration.ofHours(50)), false, null, false, now);

        studentProfileStatusRepository.saveAll(List.of(student1, student2, student3, student4, student5));

        // Act — Execute the batch reminder job
        reminderScheduler.runReminderJob();

        // Assert 1: Dispatch logs in DB
        assertTrue(reminderDispatchLogRepository.existsByStudentIdAndEventType(studentId1, ReminderEventType.INCOMPLETE_PROFILE),
                "Student 1 must have INCOMPLETE_PROFILE dispatch log");
        assertFalse(reminderDispatchLogRepository.existsByStudentIdAndEventType(studentId1, ReminderEventType.PENDING_TOUR),
                "Student 1 must NOT have PENDING_TOUR dispatch log");

        assertTrue(reminderDispatchLogRepository.existsByStudentIdAndEventType(studentId2, ReminderEventType.PENDING_TOUR),
                "Student 2 must have PENDING_TOUR dispatch log");
        assertFalse(reminderDispatchLogRepository.existsByStudentIdAndEventType(studentId2, ReminderEventType.INCOMPLETE_PROFILE),
                "Student 2 must NOT have INCOMPLETE_PROFILE dispatch log");

        assertTrue(reminderDispatchLogRepository.existsByStudentIdAndEventType(studentId3, ReminderEventType.INCOMPLETE_PROFILE),
                "Student 3 must have INCOMPLETE_PROFILE dispatch log");
        assertTrue(reminderDispatchLogRepository.existsByStudentIdAndEventType(studentId3, ReminderEventType.PENDING_TOUR),
                "Student 3 must have PENDING_TOUR dispatch log");

        assertFalse(reminderDispatchLogRepository.existsByStudentIdAndEventType(studentId4, ReminderEventType.INCOMPLETE_PROFILE),
                "Student 4 (<24h) must NOT have dispatch log");
        assertFalse(reminderDispatchLogRepository.existsByStudentIdAndEventType(studentId5, ReminderEventType.PENDING_TOUR),
                "Inactive student 5 must NOT have dispatch log");

        // Total 4 dispatch logs
        assertEquals(4, reminderDispatchLogRepository.count(), "Total dispatch logs must be exactly 4");

        // Assert 2: Notifications in DB
        List<Notification> notifications = notificationRepository.findAll();
        assertEquals(4, notifications.size(), "Total generated in-app notifications must be exactly 4");

        long profileNotificationsCount = notifications.stream()
                .filter(n -> "INCOMPLETE_PROFILE".equals(n.getEventType()))
                .count();
        long tourNotificationsCount = notifications.stream()
                .filter(n -> "PENDING_TOUR".equals(n.getEventType()))
                .count();

        assertEquals(2, profileNotificationsCount, "Should have 2 INCOMPLETE_PROFILE notifications");
        assertEquals(2, tourNotificationsCount, "Should have 2 PENDING_TOUR notifications");
    }

    @Test
    @DisplayName("GIVEN an already executed reminder run WHEN job runs a second time THEN zero duplicate notifications are created")
    void secondRunProducesZeroDuplicateNotifications() {
        Instant now = Instant.now();

        UUID studentId = UUID.randomUUID();
        StudentProfileStatus student = new StudentProfileStatus(
                studentId, Organizations.ORG_A, now.minus(Duration.ofHours(50)), false, null, true, now);
        studentProfileStatusRepository.save(student);

        // First run
        reminderScheduler.runReminderJob();

        long notificationsAfterFirstRun = notificationRepository.count();
        long dispatchLogsAfterFirstRun = reminderDispatchLogRepository.count();

        assertEquals(2, notificationsAfterFirstRun, "First run should create 2 notifications (profile + tour)");
        assertEquals(2, dispatchLogsAfterFirstRun, "First run should record 2 dispatch logs");

        // Second run on the exact same dataset
        reminderScheduler.runReminderJob();

        long notificationsAfterSecondRun = notificationRepository.count();
        long dispatchLogsAfterSecondRun = reminderDispatchLogRepository.count();

        assertEquals(notificationsAfterFirstRun, notificationsAfterSecondRun,
                "Second run must NOT create any duplicate notifications");
        assertEquals(dispatchLogsAfterFirstRun, dispatchLogsAfterSecondRun,
                "Second run must NOT create any duplicate dispatch logs");
    }
}
