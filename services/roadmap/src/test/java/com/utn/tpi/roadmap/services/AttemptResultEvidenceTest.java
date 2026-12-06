package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.dtos.ProgressDtos.ChallengeResult;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.events.ChallengeResultRectifiedPayload;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSource;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The guards that decide whether a late or rectified challenge result agrees with what
 * was already stored for an attempt. A conflict is non-retryable: replaying the same
 * event can never fix it, so it must surface a stable message key.
 */
class AttemptResultEvidenceTest {

    private static final String PREFIX = "error.event.result-conflict.";

    private static final UUID STUDENT = UUID.randomUUID();

    private static final UUID COHORT = UUID.randomUUID();

    private static final UUID CHALLENGE = UUID.randomUUID();

    private static final UUID ATTEMPT = UUID.randomUUID();

    private static final UUID CLOSURE_EVENT = UUID.randomUUID();

    /** Echoes the message key so assertions can check which rule failed. */
    private final MessageSource messages = echoingMessages();

    private static MessageSource echoingMessages() {
        MessageSource source = mock(MessageSource.class);
        when(source.getMessage(anyString(), any(Object[].class), any(Locale.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        return source;
    }

    private static XpMovementEntity.XpMovementEntityBuilder stored() {
        return XpMovementEntity.builder()
                .studentId(STUDENT).courseCohortId(COHORT).challengeId(CHALLENGE).attemptId(ATTEMPT)
                .eventId(CLOSURE_EVENT).resultRevision(1).status("PASSED").score(80).attemptNumber(1);
    }

    private static ChallengeResult closure(String status, Integer score) {
        return new ChallengeResult(COHORT, STUDENT, CHALLENGE, 10, false, true, null, score, 1, ATTEMPT, status);
    }

    private static ChallengeResultRectifiedPayload payload(Integer revision, Boolean minimums, Boolean waived,
                                                          Integer previous) {
        return new ChallengeResultRectifiedPayload(STUDENT, COHORT, ATTEMPT, CHALLENGE, revision, "PASSED", 80,
                null, minimums, null, CLOSURE_EVENT, previous, null, waived);
    }

    private void assertConflict(String reason, Runnable action) {
        NonRetryableEventException failure = assertThrows(NonRetryableEventException.class, action::run);
        assertEquals(PREFIX + reason, failure.getMessage());
    }

    @Test
    @DisplayName("an approved verdict cannot coexist with failed minimums unless they were waived")
    void verdictRequiresMinimumsUnlessWaived() {
        assertConflict("verdict",
                () -> AttemptResultEvidence.requireConsistentVerdict(ATTEMPT, true, false, messages));
        assertDoesNotThrow(
                () -> AttemptResultEvidence.requireConsistentVerdict(ATTEMPT, true, false, true, messages));
        assertDoesNotThrow(() -> AttemptResultEvidence.requireConsistentVerdict(ATTEMPT, true, null, messages));
        assertDoesNotThrow(() -> AttemptResultEvidence.requireConsistentVerdict(ATTEMPT, false, false, messages));
    }

    @Test
    @DisplayName("score must be inside 0..max, defaulting to a 100 scale when the max is unknown")
    void scoreScale() {
        assertDoesNotThrow(() -> AttemptResultEvidence.verifyScore(ATTEMPT, 100, null, messages));
        assertDoesNotThrow(() -> AttemptResultEvidence.verifyScore(ATTEMPT, null, 10, messages));
        assertDoesNotThrow(() -> AttemptResultEvidence.verifyScore(ATTEMPT, 0, 10, messages));
        assertConflict("score-scale", () -> AttemptResultEvidence.verifyScore(ATTEMPT, 101, null, messages));
        assertConflict("score-scale", () -> AttemptResultEvidence.verifyScore(ATTEMPT, -1, 10, messages));
        assertConflict("score-scale", () -> AttemptResultEvidence.verifyScore(ATTEMPT, 1, 0, messages));
    }

    @Test
    @DisplayName("a closure that matches the stored movement is accepted")
    void closureMatches() {
        assertDoesNotThrow(() -> AttemptResultEvidence.verifyClosure(stored().build(),
                closure("PASSED", 80), messages));
    }

    @Test
    @DisplayName("a closure for another student is an identity conflict")
    void closureIdentityMismatch() {
        XpMovementEntity other = stored().studentId(UUID.randomUUID()).build();

        assertConflict("closure-identity",
                () -> AttemptResultEvidence.verifyClosure(other, closure("PASSED", 80), messages));
    }

    @Test
    @DisplayName("a closure on a rectified movement (revision above 1) is an identity conflict")
    void closureAgainstRectifiedRevision() {
        XpMovementEntity rectified = stored().resultRevision(2).build();

        assertConflict("closure-identity",
                () -> AttemptResultEvidence.verifyClosure(rectified, closure("PASSED", 80), messages));
    }

    @Test
    @DisplayName("a closure with a different score is an initial-result conflict")
    void closureResultMismatch() {
        assertConflict("initial-result",
                () -> AttemptResultEvidence.verifyClosure(stored().build(), closure("PASSED", 70), messages));
    }

    @Test
    @DisplayName("rectification identity checks the closure event only when the payload names one")
    void rectificationIdentity() {
        XpMovementEntity closure = stored().build();

        assertDoesNotThrow(() -> AttemptResultEvidence.verifyIdentity(closure, payload(2, null, null, 1), messages));
        ChallengeResultRectifiedPayload otherClosure = new ChallengeResultRectifiedPayload(STUDENT, COHORT, ATTEMPT,
                CHALLENGE, 2, "PASSED", 80, null, null, null, UUID.randomUUID(), 1, null, null);
        assertConflict("rectification-identity",
                () -> AttemptResultEvidence.verifyIdentity(closure, otherClosure, messages));
    }

    @Test
    @DisplayName("a replayed revision must carry exactly the stored values; a null waiver equals false")
    void revisionReplay() {
        XpMovementEntity revision = stored().resultRevision(2).previousResultRevision(1).build();

        assertDoesNotThrow(() -> AttemptResultEvidence.verifyRevision(revision, payload(2, null, false, 1), messages));
        assertConflict("revision",
                () -> AttemptResultEvidence.verifyRevision(revision, payload(2, null, true, 1), messages));
        assertConflict("revision",
                () -> AttemptResultEvidence.verifyRevision(revision, payload(3, null, null, 1), messages));
    }

    @Test
    @DisplayName("a payload cannot point to a previous revision older than the latest stored one")
    void previousRevision() {
        XpMovementEntity last = stored().resultRevision(3).build();

        assertDoesNotThrow(() -> AttemptResultEvidence.verifyPreviousRevision(last, payload(4, null, null, 3), messages));
        assertDoesNotThrow(() -> AttemptResultEvidence.verifyPreviousRevision(last, payload(4, null, null, null), messages));
        assertConflict("previous-revision",
                () -> AttemptResultEvidence.verifyPreviousRevision(last, payload(4, null, null, 2), messages));
    }

    @Test
    @DisplayName("once minimums failed in the attempt they stay failed and cannot be overridden to true")
    void minimumsAreSticky() {
        List<XpMovementEntity> attempt = List.of(stored().requiredMinimumsMet(false).build());

        assertEquals(Boolean.FALSE, AttemptResultEvidence.minimums(attempt, null, messages));
        assertEquals(Boolean.FALSE, AttemptResultEvidence.minimums(attempt, false, messages));
        assertConflict("minimums-override", () -> AttemptResultEvidence.minimums(attempt, true, messages));
    }

    @Test
    @DisplayName("minimums fall back to the last stored value when the event does not report them")
    void minimumsFallBackToLastStored() {
        List<XpMovementEntity> attempt = List.of(stored().requiredMinimumsMet(null).build(),
                stored().requiredMinimumsMet(true).build());

        assertEquals(Boolean.TRUE, AttemptResultEvidence.minimums(attempt, null, messages));
        assertEquals(Boolean.FALSE, AttemptResultEvidence.minimums(attempt, false, messages));
    }

    @Test
    @DisplayName("the score scale is inherited when absent and cannot change once known")
    void scaleCannotChange() {
        List<XpMovementEntity> attempt = List.of(stored().maxScore(10).build());

        assertEquals(10, AttemptResultEvidence.scale(attempt, null, messages));
        assertEquals(10, AttemptResultEvidence.scale(attempt, 10, messages));
        assertConflict("scale-changed", () -> AttemptResultEvidence.scale(attempt, 100, messages));
        assertNull(AttemptResultEvidence.scale(List.of(stored().build()), null, messages));
        assertEquals(100, AttemptResultEvidence.scale(List.of(stored().build()), 100, messages));
    }
}
