package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.integration.profile.StudentAccountStatus;
import com.utn.socialnotifications.notifications.model.ReminderEventType;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BasicReminderRuleEvaluatorTest {

    private BasicReminderRuleEvaluator evaluator;

    @BeforeEach
    void setUp() {
        evaluator = new BasicReminderRuleEvaluator();
    }

    @Test
    void returnsEmptyListWhenStatusIsNull() {
        List<ReminderEventType> events = evaluator.evaluate(null);
        assertTrue(events.isEmpty());
    }

    @Test
    void triggersIncompleteProfileWhenProfileNotCompleted() {
        StudentAccountStatus status = new StudentAccountStatus(
                UUID.randomUUID(), Organizations.ORG_A, Instant.now(), false, Instant.now());

        List<ReminderEventType> events = evaluator.evaluate(status);

        assertEquals(1, events.size());
        assertTrue(events.contains(ReminderEventType.INCOMPLETE_PROFILE));
    }

    @Test
    void triggersPendingTourWhenTourNotCompletedAndFirstLoginPresent() {
        StudentAccountStatus status = new StudentAccountStatus(
                UUID.randomUUID(), Organizations.ORG_A, Instant.now(), true, null);

        List<ReminderEventType> events = evaluator.evaluate(status);

        assertEquals(1, events.size());
        assertTrue(events.contains(ReminderEventType.PENDING_TOUR));
    }

    @Test
    void triggersBothWhenProfileIncompleteAndTourPending() {
        StudentAccountStatus status = new StudentAccountStatus(
                UUID.randomUUID(), Organizations.ORG_A, Instant.now(), false, null);

        List<ReminderEventType> events = evaluator.evaluate(status);

        assertEquals(2, events.size());
        assertTrue(events.contains(ReminderEventType.INCOMPLETE_PROFILE));
        assertTrue(events.contains(ReminderEventType.PENDING_TOUR));
    }

    @Test
    void triggersNothingWhenEverythingCompleted() {
        StudentAccountStatus status = new StudentAccountStatus(
                UUID.randomUUID(), Organizations.ORG_A, Instant.now(), true, Instant.now());

        List<ReminderEventType> events = evaluator.evaluate(status);

        assertTrue(events.isEmpty());
    }

    @Test
    void triggersNothingWhenStudentNeverLoggedIn() {
        StudentAccountStatus status = new StudentAccountStatus(
                UUID.randomUUID(), Organizations.ORG_A, null, true, null);

        List<ReminderEventType> events = evaluator.evaluate(status);

        assertTrue(events.isEmpty());
    }
}
