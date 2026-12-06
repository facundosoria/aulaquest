package com.utn.socialnotifications.chat.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

/**
 * Global presence of a person, independent of which chat they are looking at (HU3/18, T01).
 *
 * <p>Unlike the per-channel presence, a query here answers "no data" instead of "nobody online"
 * when Redis cannot be reached: the story forbids reporting a state that was never read.</p>
 */
@DisplayName("HU3/18 / T01 — Global user presence")
class ChatUserPresenceTest {

    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();

    private StringRedisTemplate redis;
    private ValueOperations<String, String> values;
    private ChatRedisGuard guard;
    private ChatUserPresence presence;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        guard = new ChatRedisGuard(new SimpleMeterRegistry());
        presence = new ChatUserPresence(redis, guard);
    }

    @Test
    @DisplayName("Going online writes one key for the person, with the expiry window")
    void goingOnlineWritesOneKeyForThePersonWithTheExpiryWindow() {
        presence.markOnline(ana);

        verify(values).set("chat:presence:user:" + ana, "1", ChatUserPresence.WINDOW);
    }

    @Test
    @DisplayName("The window is the same 60 s the per-channel presence uses")
    void theWindowIsTheSameSixtySecondsThePerChannelPresenceUses() {
        assertThat(ChatUserPresence.WINDOW).isEqualTo(Duration.ofSeconds(60)).isEqualTo(ChatPresence.WINDOW);
    }

    @Test
    @DisplayName("Only the people Redis answered for are online")
    void onlyThePeopleRedisAnsweredForAreOnline() {
        when(values.multiGet(List.of("chat:presence:user:" + ana, "chat:presence:user:" + bruno)))
                .thenReturn(Arrays.asList("1", null));

        assertThat(presence.onlineAmong(List.of(ana, bruno))).contains(Set.of(ana));
    }

    @Test
    @DisplayName("Nobody online is an answer, and it is not the same as no data")
    void nobodyOnlineIsAnAnswerAndItIsNotTheSameAsNoData() {
        when(values.multiGet(any())).thenReturn(Arrays.asList(null, null));

        Optional<Set<UUID>> online = presence.onlineAmong(List.of(ana, bruno));

        assertThat(online).isPresent();
        assertThat(online.orElseThrow()).isEmpty();
    }

    @Test
    @DisplayName("Asking about nobody does not reach Redis")
    void askingAboutNobodyDoesNotReachRedis() {
        assertThat(presence.onlineAmong(List.of())).contains(Set.of());

        verifyNoInteractions(values);
    }

    @Test
    @DisplayName("A Redis failure answers no data, never a false offline")
    void aRedisFailureAnswersNoDataNeverAFalseOffline() {
        when(values.multiGet(any())).thenThrow(new QueryTimeoutException("redis down"));

        assertThat(presence.onlineAmong(List.of(ana))).isEmpty();
    }

    @Test
    @DisplayName("A Redis failure while going online is swallowed, so the chat keeps working")
    void aRedisFailureWhileGoingOnlineIsSwallowed() {
        doThrow(new QueryTimeoutException("redis down"))
                .when(values).set(anyString(), eq("1"), any(Duration.class));

        presence.markOnline(ana);
    }

    @Test
    @DisplayName("While the guard is open nothing is written and queries answer no data")
    void whileTheGuardIsOpenNothingIsWrittenAndQueriesAnswerNoData() {
        tripTheGuard();

        presence.markOnline(ana);

        verify(values, never()).set(anyString(), anyString(), any(Duration.class));
        assertThat(presence.onlineAmong(List.of(ana))).isEmpty();
    }

    /**
     * Drives the shared guard open the way a real outage would, through repeated failures.
     */
    private void tripTheGuard() {
        for (int attempt = 0; attempt < ChatRedisGuard.FAILURES_TO_OPEN; attempt++) {
            guard.failure();
        }
    }
}
