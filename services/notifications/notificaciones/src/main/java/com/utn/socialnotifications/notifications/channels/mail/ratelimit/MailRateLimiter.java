package com.utn.socialnotifications.notifications.channels.mail.ratelimit;

import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties;
import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;
import org.springframework.stereotype.Component;

@Component
public class MailRateLimiter {

    private static final long MINUTE = 60_000L;
    private static final long TEN_MINUTES = 600_000L;

    private final TokenBucket bucket;
    private final MailingProperties properties;

    public MailRateLimiter(final TokenBucket tokenBucket, final MailingProperties mailingProperties) {
        this.bucket = tokenBucket;
        this.properties = mailingProperties;
    }

    public RateLimitResult check(final String producer, final String recipient) {
        MailingProperties.RateLimitProperties limits = properties.ratelimit();
        int producerLimit = limits.producers().getOrDefault(producer, limits.perProducerPerMinute());
        if (!bucket.tryConsume("producer:" + producer, producerLimit, MINUTE)) {
            return RateLimitResult.rejected(FailureReason.PRODUCER_QUOTA);
        }
        if (!bucket.tryConsume("recipient:" + recipient, limits.perRecipientPer10Min(), TEN_MINUTES)) {
            return RateLimitResult.rejected(FailureReason.RECIPIENT_QUOTA);
        }
        return RateLimitResult.accepted();
    }
}
