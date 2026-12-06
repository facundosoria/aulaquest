package com.utn.socialnotifications.notifications.channels.mail.ratelimit;

public interface TokenBucket {

    boolean tryConsume(String key, int maxTokens, long windowMillis);
}
