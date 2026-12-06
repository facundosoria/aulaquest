package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.configs.GitHubRepositoryProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lets a GITHUB_REPO content be refreshed once per cooldown: each refresh
 * spends three calls of the GitHub quota the whole service shares.
 */
// In memory: the service runs as one instance and a restart forgets a minute.
@Component
public class RepositoryRefreshGate {

    /** Least time between two refreshes of a content; zero turns it off. */
    private final Duration cooldown;

    /** Source of the current time. */
    private final Clock clock;

    /** When each content was last refreshed, while it is in its cooldown. */
    private final Map<UUID, Instant> lastRefresh = new ConcurrentHashMap<>();

    /**
     * @param properties GitHub repository settings
     */
    @Autowired
    public RepositoryRefreshGate(GitHubRepositoryProperties properties) {
        this(properties.refreshCooldown(), Clock.systemUTC());
    }

    RepositoryRefreshGate(Duration refreshCooldown, Clock refreshClock) {
        this.cooldown = refreshCooldown;
        this.clock = refreshClock;
    }

    /**
     * Takes the refresh of a content, or rejects it while it is in its cooldown.
     *
     * @param contentId content about to be refreshed
     */
    public void claim(UUID contentId) {
        if (cooldown.isZero()) {
            return;
        }
        Instant now = clock.instant();
        lastRefresh.values().removeIf(at -> !now.isBefore(at.plus(cooldown)));
        Instant previous = lastRefresh.putIfAbsent(contentId, now);
        if (previous != null) {
            Duration left = Duration.between(now, previous.plus(cooldown));
            throw RepositoryErrors.refreshTooSoon(left.toSeconds() + (left.toNanosPart() > 0 ? 1 : 0));
        }
    }
}
