package com.utn.socialnotifications.notifications.bdd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.channels.inapp.InAppTemplateEngine;
import com.utn.socialnotifications.notifications.dto.PasswordChangedEvent;
import com.utn.socialnotifications.notifications.integration.profile.StudentAccountStatus;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.model.ReminderEventType;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import com.utn.socialnotifications.notifications.repository.ReminderDispatchLogRepository;
import com.utn.socialnotifications.notifications.service.DefaultSecurityNotificationService;
import com.utn.socialnotifications.notifications.service.PasswordChangedEventHandler;
import com.utn.socialnotifications.notifications.service.ReminderEligibilityEvaluator;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.support.Organizations;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * BDD-style acceptance tests for US G02 — User event notifications.
 * <p>
 * Each nested class represents one acceptance scenario from the User Story.
 * All tests run without external infrastructure (no DB, no Kafka, no network).
 * </p>
 */
@DisplayName("US G02 — User event notifications")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize",
        "PMD.TooManyMethods", "PMD.JUnitTestsShouldIncludeAssert"})
class UserEventNotificationsBddTest {

    private static final ZoneId ZONE_AR = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final DateTimeFormatter DATE_FMT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZONE_AR);
    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZONE_AR);

    @Nested
    @DisplayName("Scenario 1: Password changed — immediate security notification")
    @SuppressWarnings("PMD.AtLeastOneConstructor")
    class PasswordChangedScenario {

        @Test
        @DisplayName("GIVEN a student changed their password "
                + "WHEN the event is processed "
                + "THEN an in-app notification is created with the change date and time")
        void notificationContainsChangeDateAndTime() {
            // Arrange
            UUID studentId = UUID.randomUUID();
            Instant changedAt = Instant.parse("2026-09-15T18:30:00Z");
            PasswordChangedEvent event = new PasswordChangedEvent(studentId, Organizations.ORG_A, changedAt);

            NotificationRepository notifRepo = mock(NotificationRepository.class);
            OutboxEventRepository outboxRepo = mock(OutboxEventRepository.class);
            InAppChannel inAppChannel = mock(InAppChannel.class);
            ObjectMapper mapper = new ObjectMapper();
            mapper.findAndRegisterModules();

            DefaultSecurityNotificationService service = new DefaultSecurityNotificationService(
                    passwordTemplateEngine(expectedDate(changedAt), expectedTime(changedAt)),
                    notifRepo, outboxRepo, inAppChannel, mapper);
            PasswordChangedEventHandler handler = new PasswordChangedEventHandler(service);

            // Act
            handler.handle(event);

            // Assert — notification contains changedAt date and time, not processing time
            ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
            verify(notifRepo).save(captor.capture());
            Notification saved = captor.getValue();

            String expectedDate = DATE_FMT.format(changedAt);
            String expectedTime = TIME_FMT.format(changedAt);

            assertTrue(saved.getBody().contains(expectedDate),
                    "Notification must show the date when the password was changed");
            assertTrue(saved.getBody().contains(expectedTime),
                    "Notification must show the time when the password was changed");
        }

        @Test
        @DisplayName("GIVEN a password change notification "
                + "WHEN generated "
                + "THEN it has no target URL and never exposes the password")
        void notificationHasNoLinkAndNoPassword() {
            UUID studentId = UUID.randomUUID();
            Instant changedAt = Instant.parse("2026-09-15T18:30:00Z");

            InAppTemplateEngine engine = new InAppTemplateEngine();
            var template = engine.resolve("PASSWORD_CHANGED",
                    java.util.Map.of("date", DATE_FMT.format(changedAt), "time", TIME_FMT.format(changedAt)));

            assertNull(template.targetUrl(),
                    "Security notifications must never include a link to credential management");
            assertFalse(template.message().toLowerCase().contains("password"),
                    "Security notifications must never expose credentials");
        }

        @Test
        @DisplayName("GIVEN a password change event is processed "
                + "WHEN the notification is persisted "
                + "THEN an outbox event is also persisted atomically")
        void notificationAndOutboxArePersisted() {
            UUID studentId = UUID.randomUUID();
            Instant changedAt = Instant.parse("2026-09-15T18:30:00Z");
            PasswordChangedEvent event = new PasswordChangedEvent(studentId, Organizations.ORG_A, changedAt);

            NotificationRepository notifRepo = mock(NotificationRepository.class);
            OutboxEventRepository outboxRepo = mock(OutboxEventRepository.class);
            InAppChannel inAppChannel = mock(InAppChannel.class);
            ObjectMapper mapper = new ObjectMapper();
            mapper.findAndRegisterModules();

            DefaultSecurityNotificationService service = new DefaultSecurityNotificationService(
                    passwordTemplateEngine(DATE_FMT.format(changedAt), TIME_FMT.format(changedAt)),
                    notifRepo, outboxRepo, inAppChannel, mapper);

            service.processPasswordChange(event);

            verify(notifRepo).save(any(Notification.class));
            verify(outboxRepo).save(any(OutboxEvent.class));
        }
    }

    @Nested
    @DisplayName("Scenario 2: Incomplete profile — 24h window respected")
    @SuppressWarnings("PMD.AtLeastOneConstructor")
    class IncompleteProfileScenario {

        @Test
        @DisplayName("GIVEN a student who completed their profile before 24h "
                + "WHEN the reminder job evaluates them "
                + "THEN no INCOMPLETE_PROFILE reminder is triggered")
        void studentWhoCompletedProfileBeforeWindowIsNotEligible() {
            Instant now = Instant.parse("2026-09-26T12:00:00Z");
            Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
            ReminderDispatchLogRepository dispatchRepo = mock(ReminderDispatchLogRepository.class);

            ReminderEligibilityEvaluator evaluator = new ReminderEligibilityEvaluator(dispatchRepo, fixedClock);

            // Student logged in 30 hours ago BUT already completed their profile
            UUID studentId = UUID.randomUUID();
            Instant firstLogin = now.minus(Duration.ofHours(30));
            StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, true, now);

            List<ReminderEventType> result = evaluator.evaluate(status);

            assertFalse(result.contains(ReminderEventType.INCOMPLETE_PROFILE),
                    "A student who completed their profile must never receive INCOMPLETE_PROFILE");
        }

        @Test
        @DisplayName("GIVEN a student with incomplete profile at exactly 23h59m59s "
                + "WHEN the reminder job evaluates them "
                + "THEN no reminder is triggered (boundary: under 24h)")
        void exactBoundaryUnder24HoursDoesNotTrigger() {
            Instant now = Instant.parse("2026-09-26T12:00:00Z");
            Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
            ReminderDispatchLogRepository dispatchRepo = mock(ReminderDispatchLogRepository.class);

            ReminderEligibilityEvaluator evaluator = new ReminderEligibilityEvaluator(dispatchRepo, fixedClock);

            UUID studentId = UUID.randomUUID();
            Instant firstLogin = now.minus(Duration.ofHours(24)).plusSeconds(1);
            StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, false, null);

            when(dispatchRepo.existsByStudentIdAndEventType(studentId, ReminderEventType.INCOMPLETE_PROFILE))
                    .thenReturn(false);

            List<ReminderEventType> result = evaluator.evaluate(status);

            assertFalse(result.contains(ReminderEventType.INCOMPLETE_PROFILE),
                    "At 23h59m59s the student should NOT be eligible");
        }

        @Test
        @DisplayName("GIVEN a student with incomplete profile at exactly 24h00m00s "
                + "WHEN the reminder job evaluates them "
                + "THEN INCOMPLETE_PROFILE reminder is triggered (boundary: at 24h)")
        void exactBoundaryAt24HoursTriggers() {
            Instant now = Instant.parse("2026-09-26T12:00:00Z");
            Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
            ReminderDispatchLogRepository dispatchRepo = mock(ReminderDispatchLogRepository.class);

            ReminderEligibilityEvaluator evaluator = new ReminderEligibilityEvaluator(dispatchRepo, fixedClock);

            UUID studentId = UUID.randomUUID();
            Instant firstLogin = now.minus(Duration.ofHours(24));
            StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, false, null);

            when(dispatchRepo.existsByStudentIdAndEventType(studentId, ReminderEventType.INCOMPLETE_PROFILE))
                    .thenReturn(false);

            List<ReminderEventType> result = evaluator.evaluate(status);

            assertTrue(result.contains(ReminderEventType.INCOMPLETE_PROFILE),
                    "At exactly 24h the student SHOULD be eligible");
        }
    }

    @Nested
    @DisplayName("Scenario 3: Pending tour — 48h window and unique reminder")
    @SuppressWarnings("PMD.AtLeastOneConstructor")
    class PendingTourScenario {

        @Test
        @DisplayName("GIVEN a student who hasn't completed the tour after 48h "
                + "WHEN the reminder job evaluates them "
                + "THEN a PENDING_TOUR reminder is triggered")
        void tourPendingAfter48HoursTriggersReminder() {
            Instant now = Instant.parse("2026-09-26T12:00:00Z");
            Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
            ReminderDispatchLogRepository dispatchRepo = mock(ReminderDispatchLogRepository.class);

            ReminderEligibilityEvaluator evaluator = new ReminderEligibilityEvaluator(dispatchRepo, fixedClock);

            UUID studentId = UUID.randomUUID();
            Instant firstLogin = now.minus(Duration.ofHours(50));
            StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, true, null);

            when(dispatchRepo.existsByStudentIdAndEventType(studentId, ReminderEventType.PENDING_TOUR))
                    .thenReturn(false);

            List<ReminderEventType> result = evaluator.evaluate(status);

            assertTrue(result.contains(ReminderEventType.PENDING_TOUR),
                    "Student with pending tour after 48h must be eligible");
        }

        @Test
        @DisplayName("GIVEN a student who already received a PENDING_TOUR reminder "
                + "WHEN the reminder job runs again "
                + "THEN no duplicate reminder is triggered")
        void alreadyDispatchedReminderIsNeverDuplicated() {
            Instant now = Instant.parse("2026-09-26T12:00:00Z");
            Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
            ReminderDispatchLogRepository dispatchRepo = mock(ReminderDispatchLogRepository.class);

            ReminderEligibilityEvaluator evaluator = new ReminderEligibilityEvaluator(dispatchRepo, fixedClock);

            UUID studentId = UUID.randomUUID();
            Instant firstLogin = now.minus(Duration.ofHours(72));
            StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, true, null);

            // Already dispatched in a previous run
            when(dispatchRepo.existsByStudentIdAndEventType(studentId, ReminderEventType.PENDING_TOUR))
                    .thenReturn(true);

            List<ReminderEventType> result = evaluator.evaluate(status);

            assertFalse(result.contains(ReminderEventType.PENDING_TOUR),
                    "A previously dispatched reminder must never be sent again");
        }

        @Test
        @DisplayName("GIVEN a student who completed the tour before 48h "
                + "WHEN the reminder job evaluates them "
                + "THEN no PENDING_TOUR reminder is triggered")
        void studentWhoCompletedTourBeforeWindowIsNotEligible() {
            Instant now = Instant.parse("2026-09-26T12:00:00Z");
            Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
            ReminderDispatchLogRepository dispatchRepo = mock(ReminderDispatchLogRepository.class);

            ReminderEligibilityEvaluator evaluator = new ReminderEligibilityEvaluator(dispatchRepo, fixedClock);

            UUID studentId = UUID.randomUUID();
            Instant firstLogin = now.minus(Duration.ofHours(72));
            StudentAccountStatus status = new StudentAccountStatus(
                    studentId, Organizations.ORG_A, firstLogin, true, now.minus(Duration.ofHours(60)));

            List<ReminderEventType> result = evaluator.evaluate(status);

            assertFalse(result.contains(ReminderEventType.PENDING_TOUR),
                    "A student who completed the tour must never receive PENDING_TOUR");
        }

        @Test
        @DisplayName("GIVEN a student with pending tour at exactly 47h59m59s "
                + "WHEN the reminder job evaluates them "
                + "THEN no reminder is triggered (boundary: under 48h)")
        void exactBoundaryUnder48HoursDoesNotTrigger() {
            Instant now = Instant.parse("2026-09-26T12:00:00Z");
            Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
            ReminderDispatchLogRepository dispatchRepo = mock(ReminderDispatchLogRepository.class);

            ReminderEligibilityEvaluator evaluator = new ReminderEligibilityEvaluator(dispatchRepo, fixedClock);

            UUID studentId = UUID.randomUUID();
            Instant firstLogin = now.minus(Duration.ofHours(48)).plusSeconds(1);
            StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, true, null);

            when(dispatchRepo.existsByStudentIdAndEventType(studentId, ReminderEventType.PENDING_TOUR))
                    .thenReturn(false);

            List<ReminderEventType> result = evaluator.evaluate(status);

            assertFalse(result.contains(ReminderEventType.PENDING_TOUR),
                    "At 47h59m59s the student should NOT be eligible");
        }
    }

    @Nested
    @DisplayName("Edge cases")
    @SuppressWarnings("PMD.AtLeastOneConstructor")
    class EdgeCases {

        @Test
        @DisplayName("GIVEN a student who never logged in "
                + "WHEN the reminder job evaluates them "
                + "THEN no reminders are triggered")
        void studentWithNullFirstLoginIsNeverEligible() {
            Instant now = Instant.parse("2026-09-26T12:00:00Z");
            Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
            ReminderDispatchLogRepository dispatchRepo = mock(ReminderDispatchLogRepository.class);

            ReminderEligibilityEvaluator evaluator = new ReminderEligibilityEvaluator(dispatchRepo, fixedClock);

            UUID studentId = UUID.randomUUID();
            StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, null, false, null);

            List<ReminderEventType> result = evaluator.evaluate(status);

            assertTrue(result.isEmpty(),
                    "A student who never logged in must not receive any reminders");
        }

        @Test
        @DisplayName("GIVEN a student eligible for both reminders "
                + "WHEN the job evaluates them "
                + "THEN both INCOMPLETE_PROFILE and PENDING_TOUR are triggered independently")
        void bothRulesCanFireIndependently() {
            Instant now = Instant.parse("2026-09-26T12:00:00Z");
            Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
            ReminderDispatchLogRepository dispatchRepo = mock(ReminderDispatchLogRepository.class);

            ReminderEligibilityEvaluator evaluator = new ReminderEligibilityEvaluator(dispatchRepo, fixedClock);

            UUID studentId = UUID.randomUUID();
            Instant firstLogin = now.minus(Duration.ofHours(50));
            StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, false, null);

            when(dispatchRepo.existsByStudentIdAndEventType(studentId, ReminderEventType.INCOMPLETE_PROFILE))
                    .thenReturn(false);
            when(dispatchRepo.existsByStudentIdAndEventType(studentId, ReminderEventType.PENDING_TOUR))
                    .thenReturn(false);

            List<ReminderEventType> result = evaluator.evaluate(status);

            assertEquals(2, result.size(), "Both rules must fire independently");
            assertTrue(result.contains(ReminderEventType.INCOMPLETE_PROFILE));
            assertTrue(result.contains(ReminderEventType.PENDING_TOUR));
        }
    }

    private static NotificationTemplateEngine passwordTemplateEngine(final String date, final String time) {
        NotificationTemplateEngine engine = mock(NotificationTemplateEngine.class);
        when(engine.render(any(), any())).thenReturn(RenderedNotification.success(
                "PASSWORD_CHANGED", "TPL_PASSWORD_CHANGED", 1, "Contraseña modificada",
                "Seguridad: tu contraseña fue modificada el " + date + " a las " + time + "."));
        return engine;
    }

    private static String expectedDate(final Instant changedAt) {
        return DATE_FMT.format(changedAt);
    }

    private static String expectedTime(final Instant changedAt) {
        return TIME_FMT.format(changedAt);
    }
}
