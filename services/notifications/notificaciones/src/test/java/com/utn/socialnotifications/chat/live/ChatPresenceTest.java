package com.utn.socialnotifications.chat.live;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;

class ChatPresenceTest {

    private static final UUID CHANNEL_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final String SESSION_A = "session-a";
    private static final String SESSION_B = "session-b";
    private static final String KEY = ChatPresence.KEY_PREFIX + CHANNEL_ID;
    private static final String SESSIONS_KEY = ChatPresence.SESSIONS_KEY_PREFIX + CHANNEL_ID + ":" + USER_ID;

    private StringRedisTemplate redis;
    private ZSetOperations<String, String> zset;
    private SetOperations<String, String> sessions;
    private ChatPresence presence;

    @BeforeEach
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        zset = mock(ZSetOperations.class);
        sessions = mock(SetOperations.class);
        when(redis.opsForZSet()).thenReturn(zset);
        when(redis.opsForSet()).thenReturn(sessions);
        presence = new ChatPresence(redis, new ChatRedisGuard(new SimpleMeterRegistry()));
    }

    @Test
    void somebodyWhoRenewedInsideTheWindowIsInTheRoom() {
        when(zset.score(KEY, USER_ID.toString())).thenReturn((double) Instant.now().getEpochSecond());

        assertTrue(presence.isPresent(CHANNEL_ID, USER_ID));
    }

    @Test
    void somebodyWhoStoppedRenewingOrNeverCameIsNotInTheRoom() {
        double stale = Instant.now().getEpochSecond() - ChatPresence.WINDOW.toSeconds() - 1;
        when(zset.score(KEY, USER_ID.toString())).thenReturn(stale);
        UUID stranger = UUID.randomUUID();

        assertFalse(presence.isPresent(CHANNEL_ID, USER_ID));
        assertFalse(presence.isPresent(CHANNEL_ID, stranger));
    }

    @Test
    void aRedisThatFailsReportsNobodyInTheRoom() {
        when(zset.score(anyString(), anyString())).thenThrow(new QueryTimeoutException("redis down"));

        assertFalse(presence.isPresent(CHANNEL_ID, USER_ID));
    }

    @Test
    void theLastSessionToLeaveTakesSomebodyOutOfTheRoomAtOnce() {
        when(sessions.size(SESSIONS_KEY)).thenReturn(0L);

        presence.markAbsent(CHANNEL_ID, USER_ID, SESSION_A);

        verify(sessions).remove(SESSIONS_KEY, SESSION_A);
        verify(zset).remove(KEY, USER_ID.toString());
    }

    @Test
    void leavingWithAnotherSessionStillInTheRoomKeepsSomebodyThere() {
        when(sessions.size(SESSIONS_KEY)).thenReturn(1L);

        presence.markAbsent(CHANNEL_ID, USER_ID, SESSION_A);

        verify(sessions).remove(SESSIONS_KEY, SESSION_A);
        verify(zset, never()).remove(anyString(), any(Object[].class));
    }

    @Test
    void anExpiredSessionSetCountsAsNoSessionLeft() {
        when(sessions.size(SESSIONS_KEY)).thenReturn(null);

        presence.markAbsent(CHANNEL_ID, USER_ID, SESSION_A);

        verify(zset).remove(KEY, USER_ID.toString());
    }

    @Test
    void doesNotFailASessionLeavingWhenRedisIsDown() {
        when(sessions.remove(anyString(), any(Object[].class))).thenThrow(new QueryTimeoutException("redis is gone"));

        assertDoesNotThrow(() -> presence.markAbsent(CHANNEL_ID, USER_ID, SESSION_A));
        verify(zset, never()).remove(anyString(), any(Object[].class));
    }

    @Test
    void scoresSomebodyWithTheSecondTheyWereSeen() {
        double before = Instant.now().getEpochSecond();

        presence.markPresent(CHANNEL_ID, USER_ID, SESSION_A);

        ArgumentCaptor<Double> score = ArgumentCaptor.forClass(Double.class);
        verify(zset).add(eq(KEY), eq(USER_ID.toString()), score.capture());
        assertTrue(score.getValue() >= before);
        verify(redis).expire(KEY, ChatPresence.WINDOW);
    }

    @Test
    void remembersEachSessionAndRenewsTheirExpiry() {
        presence.markPresent(CHANNEL_ID, USER_ID, SESSION_A);
        presence.markPresent(CHANNEL_ID, USER_ID, SESSION_B);

        verify(sessions).add(SESSIONS_KEY, SESSION_A);
        verify(sessions).add(SESSIONS_KEY, SESSION_B);
        verify(redis, times(2)).expire(SESSIONS_KEY, ChatPresence.WINDOW);
    }

    @Test
    void readsOnlyWhoRenewedInsideTheWindowAndPrunesTheRest() {
        when(zset.rangeByScore(eq(KEY), anyDouble(), anyDouble())).thenReturn(Set.of(USER_ID.toString()));

        assertEquals(Set.of(USER_ID), presence.present(CHANNEL_ID));

        ArgumentCaptor<Double> oldest = ArgumentCaptor.forClass(Double.class);
        verify(zset).removeRangeByScore(eq(KEY), eq(Double.NEGATIVE_INFINITY), oldest.capture());
        double expected = Instant.now().getEpochSecond() - ChatPresence.WINDOW.toSeconds();
        assertTrue(Math.abs(oldest.getValue() - expected) <= 1);
    }

    @Test
    void theWindowSurvivesOneMissedHeartbeatAndNotTwo() {
        Duration heartbeat = Duration.ofSeconds(25);

        assertTrue(ChatPresence.WINDOW.compareTo(heartbeat.multipliedBy(2)) > 0);
        assertTrue(ChatPresence.WINDOW.compareTo(heartbeat.multipliedBy(3)) < 0);
    }

    @Test
    void reportsAnEmptyChannelWhenRedisIsDown() {
        when(zset.rangeByScore(anyString(), anyDouble(), anyDouble()))
                .thenThrow(new QueryTimeoutException("redis is gone"));

        assertEquals(Set.of(), presence.present(CHANNEL_ID));
    }

    @Test
    void doesNotFailASessionWhenRedisIsDown() {
        when(zset.add(anyString(), anyString(), anyDouble()))
                .thenThrow(new QueryTimeoutException("redis is gone"));

        assertDoesNotThrow(() -> presence.markPresent(CHANNEL_ID, USER_ID, SESSION_A));
        verify(redis, never()).expire(KEY, ChatPresence.WINDOW);
    }

    @Test
    void doesNotFailASessionWhenTheSessionSetFails() {
        when(sessions.add(anyString(), anyString())).thenThrow(new QueryTimeoutException("redis is gone"));

        assertDoesNotThrow(() -> presence.markPresent(CHANNEL_ID, USER_ID, SESSION_A));
    }
}
