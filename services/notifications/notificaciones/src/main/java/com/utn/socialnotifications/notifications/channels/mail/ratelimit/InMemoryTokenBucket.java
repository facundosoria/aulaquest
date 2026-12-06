package com.utn.socialnotifications.notifications.channels.mail.ratelimit;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Component;

@Component
public class InMemoryTokenBucket implements TokenBucket {

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;

    public InMemoryTokenBucket() {
        this(Clock.systemUTC());
    }

    InMemoryTokenBucket(final Clock clockValue) {
        this.clock = clockValue;
    }

    @Override
    public boolean tryConsume(final String key, final int maxTokens, final long windowMillis) {
        if (maxTokens <= 0) {
            return false;
        }
        long now = clock.millis();
        AtomicBoolean allowed = new AtomicBoolean(false);
        windows.compute(key, (ignored, current) -> {
            if (current == null || now - current.startedAt >= windowMillis) {
                allowed.set(true);
                return new Window(now, 1);
            }
            if (current.used >= maxTokens) {
                return current;
            }
            allowed.set(true);
            return new Window(current.startedAt, current.used + 1);
        });
        return allowed.get();
    }

    private record Window(long startedAt, int used) {
    }
}