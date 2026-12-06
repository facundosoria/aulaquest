package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.integration.profile.StudentAccountStatus;
import com.utn.socialnotifications.notifications.model.ReminderEventType;
import com.utn.socialnotifications.notifications.repository.ReminderDispatchLogRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ReminderEligibilityEvaluatorTest {

    private static final Instant NOW = Instant.parse("2026-09-26T12:00:00Z");

    private ReminderDispatchLogRepository dispatchLogRepository;
    private Clock fixedClock;
    private ReminderEligibilityEvaluator evaluator;

    @BeforeEach
    void setUp() {
        dispatchLogRepository = mock(ReminderDispatchLogRepository.class);
        fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        evaluator = new ReminderEligibilityEvaluator(dispatchLogRepository, fixedClock);
    }

    @Test
    void incompleteProfileUnder24HoursIsNotEligible() {
        UUID studentId = UUID.randomUUID();
        // 23 hours, 59 minutes, 59 seconds ago
        Instant firstLogin = NOW.minus(Duration.ofHours(24)).plusSeconds(1);
        StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, false, NOW);

        when(dispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.INCOMPLETE_PROFILE))
                .thenReturn(false);

        List<ReminderEventType> result = evaluator.evaluate(status);

        assertFalse(result.contains(ReminderEventType.INCOMPLETE_PROFILE));
    }

    @Test
    void incompleteProfileExact24HoursIsEligible() {
        UUID studentId = UUID.randomUUID();
        // Exact 24 hours ago
        Instant firstLogin = NOW.minus(Duration.ofHours(24));
        StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, false, NOW);

        when(dispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.INCOMPLETE_PROFILE))
                .thenReturn(false);

        List<ReminderEventType> result = evaluator.evaluate(status);

        assertTrue(result.contains(ReminderEventType.INCOMPLETE_PROFILE));
    }

    @Test
    void incompleteProfileOver24HoursIsEligible() {
        UUID studentId = UUID.randomUUID();
        // 30 hours ago
        Instant firstLogin = NOW.minus(Duration.ofHours(30));
        StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, false, NOW);

        when(dispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.INCOMPLETE_PROFILE))
                .thenReturn(false);

        List<ReminderEventType> result = evaluator.evaluate(status);

        assertTrue(result.contains(ReminderEventType.INCOMPLETE_PROFILE));
    }

    @Test
    void completedProfileNeverEligibleForIncompleteReminder() {
        UUID studentId = UUID.randomUUID();
        // 40 hours ago, but profileCompleted = true (BR-01)
        Instant firstLogin = NOW.minus(Duration.ofHours(40));
        StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, true, NOW);

        when(dispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.INCOMPLETE_PROFILE))
                .thenReturn(false);

        List<ReminderEventType> result = evaluator.evaluate(status);

        assertFalse(result.contains(ReminderEventType.INCOMPLETE_PROFILE));
    }

    @Test
    void pendingTourUnder48HoursIsNotEligible() {
        UUID studentId = UUID.randomUUID();
        // 47 hours, 59 minutes, 59 seconds ago
        Instant firstLogin = NOW.minus(Duration.ofHours(48)).plusSeconds(1);
        StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, true, null);

        when(dispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.PENDING_TOUR))
                .thenReturn(false);

        List<ReminderEventType> result = evaluator.evaluate(status);

        assertFalse(result.contains(ReminderEventType.PENDING_TOUR));
    }

    @Test
    void pendingTourExact48HoursIsEligible() {
        UUID studentId = UUID.randomUUID();
        // Exact 48 hours ago
        Instant firstLogin = NOW.minus(Duration.ofHours(48));
        StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, true, null);

        when(dispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.PENDING_TOUR))
                .thenReturn(false);

        List<ReminderEventType> result = evaluator.evaluate(status);

        assertTrue(result.contains(ReminderEventType.PENDING_TOUR));
    }

    @Test
    void pendingTourOver48HoursIsEligible() {
        UUID studentId = UUID.randomUUID();
        // 72 hours ago
        Instant firstLogin = NOW.minus(Duration.ofHours(72));
        StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, true, null);

        when(dispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.PENDING_TOUR))
                .thenReturn(false);

        List<ReminderEventType> result = evaluator.evaluate(status);

        assertTrue(result.contains(ReminderEventType.PENDING_TOUR));
    }

    @Test
    void completedTourNeverEligibleForTourReminder() {
        UUID studentId = UUID.randomUUID();
        // 72 hours ago, but tourCompletedAt is set (BR-02)
        Instant firstLogin = NOW.minus(Duration.ofHours(72));
        StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, true, NOW.minus(Duration.ofHours(60)));

        when(dispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.PENDING_TOUR))
                .thenReturn(false);

        List<ReminderEventType> result = evaluator.evaluate(status);

        assertFalse(result.contains(ReminderEventType.PENDING_TOUR));
    }

    @Test
    void alreadyDispatchedRemindersAreExcluded() {
        UUID studentId = UUID.randomUUID();
        Instant firstLogin = NOW.minus(Duration.ofHours(72));
        StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, false, null);

        // Both already dispatched (BR-04)
        when(dispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.INCOMPLETE_PROFILE))
                .thenReturn(true);
        when(dispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.PENDING_TOUR))
                .thenReturn(true);

        List<ReminderEventType> result = evaluator.evaluate(status);

        assertTrue(result.isEmpty());
    }

    @Test
    void rulesAreIndependentAndCanBothBeEligibleSimultaneously() {
        UUID studentId = UUID.randomUUID();
        // 50 hours ago: >= 24h and >= 48h, neither completed, neither dispatched (BR-03)
        Instant firstLogin = NOW.minus(Duration.ofHours(50));
        StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, false, null);

        when(dispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.INCOMPLETE_PROFILE))
                .thenReturn(false);
        when(dispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.PENDING_TOUR))
                .thenReturn(false);

        List<ReminderEventType> result = evaluator.evaluate(status);

        assertEquals(2, result.size());
        assertTrue(result.contains(ReminderEventType.INCOMPLETE_PROFILE));
        assertTrue(result.contains(ReminderEventType.PENDING_TOUR));
    }

    @Test
    void studentBetween24And48HoursOnlyEligibleForProfileReminder() {
        UUID studentId = UUID.randomUUID();
        // 36 hours ago: >= 24h but < 48h
        Instant firstLogin = NOW.minus(Duration.ofHours(36));
        StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, firstLogin, false, null);

        when(dispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.INCOMPLETE_PROFILE))
                .thenReturn(false);
        when(dispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.PENDING_TOUR))
                .thenReturn(false);

        List<ReminderEventType> result = evaluator.evaluate(status);

        assertEquals(1, result.size());
        assertTrue(result.contains(ReminderEventType.INCOMPLETE_PROFILE));
        assertFalse(result.contains(ReminderEventType.PENDING_TOUR));
    }

    @Test
    void studentWithoutFirstLoginNeverEligible() {
        UUID studentId = UUID.randomUUID();
        StudentAccountStatus status = new StudentAccountStatus(studentId, Organizations.ORG_A, null, false, null);

        List<ReminderEventType> result = evaluator.evaluate(status);

        assertTrue(result.isEmpty());
    }

    @Test
    void nullStatusReturnsEmptyList() {
        List<ReminderEventType> result = evaluator.evaluate(null);
        assertTrue(result.isEmpty());
    }
}
