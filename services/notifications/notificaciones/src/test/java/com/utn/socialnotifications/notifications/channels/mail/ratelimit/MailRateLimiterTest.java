package com.utn.socialnotifications.notifications.channels.mail.ratelimit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties;
import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MailRateLimiterTest {

    private final TokenBucket bucket = mock(TokenBucket.class);
    private final MailRateLimiter limiter =
            new MailRateLimiter(bucket, new MailingProperties(null, null, 30,
                    new MailingProperties.RateLimitProperties(300, 5, Map.of()), null, Map.of()));

    @BeforeEach
    void setUp() {
        when(bucket.tryConsume(anyString(), anyInt(), anyLong())).thenReturn(true);
    }

    @Test
    void acceptsWhenBothBucketsAllow() {
        RateLimitResult result = limiter.check("producer-a", "user@example.com");
        assertTrue(result.allowed());
        assertNull(result.reason());
        verify(bucket).tryConsume("producer:producer-a", 300, 60_000L);
        verify(bucket).tryConsume("recipient:user@example.com", 5, 600_000L);
    }

    @Test
    void rejectsWithProducerQuotaWhenProducerBucketIsFull() {
        when(bucket.tryConsume("producer:producer-a", 300, 60_000L)).thenReturn(false);
        RateLimitResult result = limiter.check("producer-a", "user@example.com");
        assertFalse(result.allowed());
        assertEquals(FailureReason.PRODUCER_QUOTA, result.reason());
        verify(bucket, never()).tryConsume(eq("recipient:user@example.com"), anyInt(), anyLong());
    }

    @Test
    void rejectsWithRecipientQuotaWhenRecipientBucketIsFull() {
        when(bucket.tryConsume("recipient:user@example.com", 5, 600_000L)).thenReturn(false);
        RateLimitResult result = limiter.check("producer-a", "user@example.com");
        assertFalse(result.allowed());
        assertEquals(FailureReason.RECIPIENT_QUOTA, result.reason());
    }

    @Test
    void usesCustomProducerLimitWhenConfigured() {
        MailRateLimiter custom = new MailRateLimiter(bucket,
                new MailingProperties(null, null, 30,
                        new MailingProperties.RateLimitProperties(300, 5, Map.of("producer-a", 7)), null, Map.of()));
        RateLimitResult result = custom.check("producer-a", "user@example.com");
        assertTrue(result.allowed());
        verify(bucket).tryConsume("producer:producer-a", 7, 60_000L);
    }

    @Test
    void rateLimitResultFactories() {
        assertEquals(new RateLimitResult(true, null), RateLimitResult.accepted());
        assertEquals(new RateLimitResult(false, FailureReason.PRODUCER_QUOTA),
                RateLimitResult.rejected(FailureReason.PRODUCER_QUOTA));
    }

    @Test
    void usersServiceSendsAFullRosterWithoutTheQuotaLane() {
        MailRateLimiter users = new MailRateLimiter(new InMemoryTokenBucket(),
                new MailingProperties(null, null, 30,
                        new MailingProperties.RateLimitProperties(300, 5,
                                Map.of("tema-01-users-service", 500)), null, Map.of()));
        for (int index = 0; index < 350; index++) {
            RateLimitResult result = users.check("tema-01-users-service", "student" + index + "@example.com");
            assertTrue(result.allowed());
            assertNull(result.reason());
        }
    }
}