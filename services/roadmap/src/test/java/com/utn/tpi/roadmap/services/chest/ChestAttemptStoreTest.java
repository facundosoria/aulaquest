package com.utn.tpi.roadmap.services.chest;

import com.utn.tpi.roadmap.clients.accounting.ChestRewardReceipt;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ChestGameDtos.StudentChestStatus;
import com.utn.tpi.roadmap.entities.ChestAttemptEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.ChestAttemptState;
import com.utn.tpi.roadmap.models.ChestRewardStatus;
import com.utn.tpi.roadmap.repositories.ChestAttemptRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * State machine of a memory-card chest attempt: READY, DEALT, FIRST, then WON or LOST.
 * A winning pick leaves the reward PENDING until Accounting confirms or fails it.
 */
class ChestAttemptStoreTest {

    private static final Instant NOW = Instant.parse("2026-05-01T12:00:00Z");

    private static final BigDecimal REWARD = new BigDecimal("25");

    private static final UUID COHORT = UUID.randomUUID();

    private static final UUID STUDENT = UUID.randomUUID();

    private static final UUID ATTEMPT = UUID.randomUUID();

    private static final ChestAttemptKey KEY = new ChestAttemptKey(COHORT, STUDENT, ATTEMPT);

    private ChestAttemptRepository attempts;

    private StudentCourseRepository studentCourses;

    private ChestConfigService configService;

    private ChestAttemptStore store;

    @BeforeEach
    void setUp() {
        attempts = mock(ChestAttemptRepository.class);
        studentCourses = mock(StudentCourseRepository.class);
        configService = mock(ChestConfigService.class);
        store = new ChestAttemptStore(attempts, studentCourses, configService,
                Clock.fixed(NOW, ZoneOffset.UTC));
        stillPlayable(true, true);
    }

    private static ChestAttemptEntity attemptIn(ChestAttemptState state) {
        ChestAttemptEntity attempt = new ChestAttemptEntity();
        attempt.setCourseCohortId(COHORT);
        attempt.setStudentId(STUDENT);
        attempt.setState(state);
        attempt.setRewardStatus(ChestRewardStatus.NONE);
        if (state != ChestAttemptState.READY) {
            // The preview keeps pairs adjacent: positions 0 and 1 match, 0 and 2 do not.
            attempt.setCards(String.join(",", ChestDeck.preview()));
        }
        return attempt;
    }

    private void lock(ChestAttemptEntity attempt) {
        when(attempts.findForUpdate(ATTEMPT, COHORT, STUDENT)).thenReturn(Optional.of(attempt));
    }

    /**
     * What every pick re-checks: the enrollment, read without a lock, and the chest switch.
     * @param enrolled whether the enrollment is still active
     * @param enabled whether the professor keeps the chest on
     */
    private void stillPlayable(boolean enrolled, boolean enabled) {
        StudentCourseEntity enrollment = mock(StudentCourseEntity.class);
        when(enrollment.isActive()).thenReturn(enrolled);
        when(studentCourses.findByCourseCohortIdAndStudentId(COHORT, STUDENT)).thenReturn(Optional.of(enrollment));
        when(configService.isEnabled(COHORT)).thenReturn(enabled);
    }

    private void enrolledAndAvailable(boolean enrolled, boolean enabled, boolean available) {
        StudentCourseEntity enrollment = mock(StudentCourseEntity.class);
        when(enrollment.isActive()).thenReturn(enrolled);
        when(studentCourses.findWithLockByCourseCohortIdAndStudentId(COHORT, STUDENT))
                .thenReturn(Optional.of(enrollment));
        when(configService.isEnabled(COHORT)).thenReturn(enabled);
        StudentChestStatus status = mock(StudentChestStatus.class);
        when(status.available()).thenReturn(available);
        when(configService.checkStatus(COHORT, STUDENT)).thenReturn(status);
    }

    @Test
    @DisplayName("create stores a READY attempt with no reward")
    void createStartsReady() {
        enrolledAndAvailable(true, true, true);
        when(attempts.save(any(ChestAttemptEntity.class))).thenAnswer(call -> call.getArgument(0));

        ChestAttemptEntity created = store.create(COHORT, STUDENT);

        assertEquals(ChestAttemptState.READY, created.getState());
        assertEquals(ChestRewardStatus.NONE, created.getRewardStatus());
        assertEquals(COHORT, created.getCourseCohortId());
        assertEquals(STUDENT, created.getStudentId());
    }

    @Test
    @DisplayName("create is forbidden for a student who is not actively enrolled")
    void createRequiresActiveEnrollment() {
        enrolledAndAvailable(false, true, true);

        ApiException failure = assertThrows(ApiException.class, () -> store.create(COHORT, STUDENT));

        assertEquals("student.not-enrolled", failure.getMessageKey());
        assertEquals(HttpStatus.FORBIDDEN, failure.getStatusCode());
        verify(attempts, never()).save(any());
    }

    @Test
    @DisplayName("create is rejected when the chest is disabled or in cooldown")
    void createRespectsConfigAndCooldown() {
        enrolledAndAvailable(true, false, true);
        assertEquals("chest.disabled", assertThrows(ApiException.class, () -> store.create(COHORT, STUDENT))
                .getMessageKey());

        enrolledAndAvailable(true, true, false);
        assertEquals("chest.cooldown-active", assertThrows(ApiException.class, () -> store.create(COHORT, STUDENT))
                .getMessageKey());
    }

    @Test
    @DisplayName("deal moves READY to DEALT but is a no-op on an already dealt attempt")
    void dealIsIdempotent() {
        ChestAttemptEntity attempt = attemptIn(ChestAttemptState.READY);
        lock(attempt);

        store.deal(KEY, java.util.List.of("a", "a", "b", "b"));
        assertEquals(ChestAttemptState.DEALT, attempt.getState());
        assertEquals("a,a,b,b", attempt.getCards());

        store.deal(KEY, java.util.List.of("x", "x"));
        assertEquals("a,a,b,b", attempt.getCards());
    }

    @Test
    @DisplayName("picking before the cards are dealt is a conflict")
    void pickBeforeDeal() {
        lock(attemptIn(ChestAttemptState.READY));

        assertEquals("chest.not-started",
                assertThrows(ApiException.class, () -> store.pick(KEY, 0, REWARD)).getMessageKey());
    }

    @Test
    @DisplayName("picking outside the deck is rejected before touching the state")
    void pickOutOfRange() {
        ChestAttemptEntity attempt = attemptIn(ChestAttemptState.DEALT);
        lock(attempt);

        assertEquals("chest.card-out-of-range",
                assertThrows(ApiException.class, () -> store.pick(KEY, ChestDeck.SIZE, REWARD)).getMessageKey());
        assertEquals("chest.card-out-of-range",
                assertThrows(ApiException.class, () -> store.pick(KEY, -1, REWARD)).getMessageKey());
        assertEquals(ChestAttemptState.DEALT, attempt.getState());
    }

    @Test
    @DisplayName("the first pick records the card and moves to FIRST")
    void firstPick() {
        ChestAttemptEntity attempt = attemptIn(ChestAttemptState.DEALT);
        lock(attempt);

        store.pick(KEY, 4, REWARD);

        assertEquals(ChestAttemptState.FIRST, attempt.getState());
        assertEquals((short) 4, attempt.getFirstIndex());
        assertNull(attempt.getSecondIndex());
    }

    @Test
    @DisplayName("picking the same card twice does not resolve the attempt")
    void samePositionTwiceIsIgnored() {
        ChestAttemptEntity attempt = attemptIn(ChestAttemptState.DEALT);
        lock(attempt);
        store.pick(KEY, 4, REWARD);

        store.pick(KEY, 4, REWARD);

        assertEquals(ChestAttemptState.FIRST, attempt.getState());
        assertNull(attempt.getResolvedAt());
    }

    @Test
    @DisplayName("matching symbols win and leave the reward PENDING with the amount frozen")
    void matchingPairWins() {
        ChestAttemptEntity attempt = attemptIn(ChestAttemptState.DEALT);
        lock(attempt);
        store.pick(KEY, 0, REWARD);

        store.pick(KEY, 1, REWARD);

        assertEquals(ChestAttemptState.WON, attempt.getState());
        assertEquals(ChestRewardStatus.PENDING, attempt.getRewardStatus());
        assertEquals(REWARD, attempt.getRewardAmount());
        assertEquals(NOW, attempt.getResolvedAt());
    }

    @Test
    @DisplayName("different symbols lose and grant nothing")
    void mismatchLoses() {
        ChestAttemptEntity attempt = attemptIn(ChestAttemptState.DEALT);
        lock(attempt);
        store.pick(KEY, 0, REWARD);

        store.pick(KEY, 2, REWARD);

        assertEquals(ChestAttemptState.LOST, attempt.getState());
        assertEquals(ChestRewardStatus.NONE, attempt.getRewardStatus());
        assertNull(attempt.getRewardAmount());
        assertEquals(NOW, attempt.getResolvedAt());
    }

    @Test
    @DisplayName("a resolved attempt ignores further picks")
    void resolvedAttemptIsFrozen() {
        ChestAttemptEntity attempt = attemptIn(ChestAttemptState.DEALT);
        lock(attempt);
        store.pick(KEY, 0, REWARD);
        store.pick(KEY, 1, REWARD);

        store.pick(KEY, 5, new BigDecimal("999"));

        assertEquals(ChestAttemptState.WON, attempt.getState());
        assertEquals(REWARD, attempt.getRewardAmount());
    }

    @Test
    @DisplayName("the first pick is a conflict once the professor turns the chest off, and nothing is recorded")
    void firstPickAfterTheChestIsTurnedOff() {
        ChestAttemptEntity attempt = attemptIn(ChestAttemptState.DEALT);
        lock(attempt);
        stillPlayable(true, false);

        ApiException failure = assertThrows(ApiException.class, () -> store.pick(KEY, 0, REWARD));

        assertEquals("chest.disabled", failure.getMessageKey());
        assertEquals(HttpStatus.CONFLICT, failure.getStatusCode());
        assertEquals(ChestAttemptState.DEALT, attempt.getState());
        assertNull(attempt.getFirstIndex());
    }

    @Test
    @DisplayName("turning the chest off between both picks stops the attempt before it can win")
    void secondPickAfterTheChestIsTurnedOff() {
        ChestAttemptEntity attempt = attemptIn(ChestAttemptState.DEALT);
        lock(attempt);
        store.pick(KEY, 0, REWARD);
        stillPlayable(true, false);

        ApiException failure = assertThrows(ApiException.class, () -> store.pick(KEY, 1, REWARD));

        assertEquals("chest.disabled", failure.getMessageKey());
        assertEquals(ChestAttemptState.FIRST, attempt.getState());
        assertEquals(ChestRewardStatus.NONE, attempt.getRewardStatus());
        assertNull(attempt.getRewardAmount());
        assertNull(attempt.getResolvedAt());
    }

    @Test
    @DisplayName("a student who left the cohort after opening the attempt cannot pick")
    void pickAfterTheStudentLeftTheCohort() {
        ChestAttemptEntity attempt = attemptIn(ChestAttemptState.DEALT);
        lock(attempt);
        stillPlayable(false, true);

        ApiException failure = assertThrows(ApiException.class, () -> store.pick(KEY, 0, REWARD));

        assertEquals("student.not-enrolled", failure.getMessageKey());
        assertEquals(HttpStatus.FORBIDDEN, failure.getStatusCode());
        assertEquals(ChestAttemptState.DEALT, attempt.getState());
    }

    @Test
    @DisplayName("a pick without any enrollment row is forbidden")
    void pickWithoutEnrollment() {
        ChestAttemptEntity attempt = attemptIn(ChestAttemptState.FIRST);
        attempt.setFirstIndex((short) 0);
        lock(attempt);
        when(studentCourses.findByCourseCohortIdAndStudentId(COHORT, STUDENT)).thenReturn(Optional.empty());

        ApiException failure = assertThrows(ApiException.class, () -> store.pick(KEY, 1, REWARD));

        assertEquals("student.not-enrolled", failure.getMessageKey());
        assertEquals(ChestAttemptState.FIRST, attempt.getState());
    }

    @Test
    @DisplayName("a finished attempt still replays its result after the chest is turned off")
    void finishedAttemptReplaysWhenTheChestIsOff() {
        ChestAttemptEntity attempt = attemptIn(ChestAttemptState.DEALT);
        lock(attempt);
        store.pick(KEY, 0, REWARD);
        store.pick(KEY, 1, REWARD);
        stillPlayable(false, false);

        ChestAttemptEntity replayed = store.pick(KEY, 1, REWARD);

        assertEquals(ChestAttemptState.WON, replayed.getState());
        assertEquals(ChestRewardStatus.PENDING, replayed.getRewardStatus());
        assertEquals(REWARD, replayed.getRewardAmount());
    }

    @Test
    @DisplayName("an attempt that does not belong to the caller is reported as not found")
    void unknownAttempt() {
        when(attempts.findForUpdate(ATTEMPT, COHORT, STUDENT)).thenReturn(Optional.empty());

        ApiException failure = assertThrows(ApiException.class, () -> store.pick(KEY, 0, REWARD));

        assertEquals("chest.attempt-not-found", failure.getMessageKey());
        assertEquals(HttpStatus.NOT_FOUND, failure.getStatusCode());
    }

    @Test
    @DisplayName("confirm settles a PENDING reward once and keeps the first receipt on replays")
    void confirmOnlyFromPending() {
        ChestAttemptEntity attempt = attemptIn(ChestAttemptState.WON);
        attempt.setRewardStatus(ChestRewardStatus.PENDING);
        when(attempts.findForSettlement(ATTEMPT)).thenReturn(Optional.of(attempt));

        store.confirm(ATTEMPT, new ChestRewardReceipt("ledger-1", REWARD, new BigDecimal("125")));
        store.confirm(ATTEMPT, new ChestRewardReceipt("ledger-2", REWARD, new BigDecimal("150")));

        assertEquals(ChestRewardStatus.CONFIRMED, attempt.getRewardStatus());
        assertEquals("ledger-1", attempt.getLedgerEntryId());
        assertEquals(new BigDecimal("125"), attempt.getBalanceAfter());
    }

    @Test
    @DisplayName("fail marks only PENDING rewards as FAILED and never downgrades a confirmed one")
    void failOnlyFromPending() {
        ChestAttemptEntity pending = attemptIn(ChestAttemptState.WON);
        pending.setRewardStatus(ChestRewardStatus.PENDING);
        ChestAttemptEntity confirmed = attemptIn(ChestAttemptState.WON);
        confirmed.setRewardStatus(ChestRewardStatus.CONFIRMED);
        UUID otherAttempt = UUID.randomUUID();
        when(attempts.findForSettlement(ATTEMPT)).thenReturn(Optional.of(pending));
        when(attempts.findForSettlement(otherAttempt)).thenReturn(Optional.of(confirmed));

        store.fail(ATTEMPT);
        store.fail(otherAttempt);

        assertEquals(ChestRewardStatus.FAILED, pending.getRewardStatus());
        assertEquals(ChestRewardStatus.CONFIRMED, confirmed.getRewardStatus());
    }

    @Test
    @DisplayName("settling an unknown attempt is reported as not found")
    void settleUnknownAttempt() {
        when(attempts.findForSettlement(ATTEMPT)).thenReturn(Optional.empty());

        assertEquals("chest.attempt-not-found",
                assertThrows(ApiException.class, () -> store.fail(ATTEMPT)).getMessageKey());
    }
}
