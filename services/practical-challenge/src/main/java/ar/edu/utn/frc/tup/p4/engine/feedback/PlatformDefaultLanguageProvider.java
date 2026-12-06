package ar.edu.utn.frc.tup.p4.engine.feedback;

import ar.edu.utn.frc.tup.p4.parameters.BackofficeParameterProperties;
import ar.edu.utn.frc.tup.p4.parameters.OrganizationParameterReader;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Last known platform default feedback language ({@code SYS-01}), kept in memory so closing an attempt never waits
 * for Backoffice while it holds the attempt lock. {@link #languageFor} answers from the cache only: a missing or
 * stale entry starts one background refresh and the call still returns the last known value, or {@code es} when
 * nothing was ever read. {@link #warm} is the only blocking entry point and it is meant to run before any
 * transaction, bounded by a short timeout. A failed or empty read keeps the last known value and is retried after a
 * short pause.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class PlatformDefaultLanguageProvider {

    /** Cache key of a service-orgless read. */
    private static final UUID NO_ORGANIZATION = new UUID(0L, 0L);

    /** Optional reader of the Backoffice parameter. */
    private final ObjectProvider<OrganizationParameterReader> parameters;

    /** Executor that runs the refreshes outside the caller's thread. */
    private final Executor refresher;

    /** Owned executor to stop with the context, empty when the caller supplied a plain executor. */
    private final Optional<ExecutorService> ownedExecutor;

    /** Clock of the cache expiry. */
    private final InstantSource clock;

    /** How long a successful read is fresh. */
    private final Duration ttl;

    /** How long to wait before retrying a read that produced nothing. */
    private final Duration retryAfterFailure;

    /** Longest {@link #warm} waits for a refresh. */
    private final Duration warmTimeout;

    /** Last known value per organization. */
    private final Map<UUID, Entry> cache = new ConcurrentHashMap<>();

    /** Refreshes in flight per organization. */
    private final Map<UUID, CompletableFuture<Void>> inFlight = new ConcurrentHashMap<>();

    /**
     * Creates the production provider with its own single daemon refresh thread.
     * @param reader optional Backoffice parameter reader
     * @param properties timing selectors
     */
    @Autowired
    public PlatformDefaultLanguageProvider(ObjectProvider<OrganizationParameterReader> reader,
            BackofficeParameterProperties properties) {
        this(reader, newExecutor(), Instant::now, properties.getPlatformLanguageTtl(),
                properties.getPlatformLanguageRetry(), properties.getPlatformLanguageTimeout());
    }

    /**
     * Creates a provider with explicit collaborators, for tests.
     * @param reader optional Backoffice parameter reader
     * @param executor executor that runs the refreshes
     * @param instants clock of the cache expiry
     * @param freshFor how long a successful read is fresh
     * @param retryAfter pause before retrying a read that produced nothing
     * @param warmFor longest wait of {@link #warm}
     */
    PlatformDefaultLanguageProvider(ObjectProvider<OrganizationParameterReader> reader, Executor executor,
            InstantSource instants, Duration freshFor, Duration retryAfter, Duration warmFor) {
        this.parameters = reader;
        this.refresher = executor;
        this.ownedExecutor = Optional.of(executor).filter(ExecutorService.class::isInstance)
                .map(ExecutorService.class::cast);
        this.clock = instants;
        this.ttl = requirePositive(freshFor, "platform-language-ttl");
        this.retryAfterFailure = requirePositive(retryAfter, "platform-language-retry");
        this.warmTimeout = requirePositive(warmFor, "platform-language-timeout");
    }

    /**
     * Language to record for an attempt of the organization, never blocking on Backoffice.
     * @param organizationId owning organization of the attempt, may be null
     * @return the cached {@code es|en|pt} value, or {@code es} when none is known yet
     */
    public String languageFor(UUID organizationId) {
        UUID key = keyOf(organizationId);
        Entry known = cache.get(key);
        if (known == null || !known.freshAt(clock.instant())) {
            refresh(organizationId);
            // A same-thread executor (tests) may already have filled the entry.
            known = cache.get(key);
        }
        return known == null ? FeedbackLanguageResolver.FALLBACK_LANGUAGE : known.language();
    }

    /**
     * Makes sure the value of the organization is fresh, waiting at most the configured timeout. Call it before
     * opening a transaction; a failure or timeout only leaves the last known value in place.
     * @param organizationId owning organization of the attempt, may be null
     */
    public void warm(UUID organizationId) {
        Entry known = cache.get(keyOf(organizationId));
        if (known != null && known.freshAt(clock.instant())) {
            return;
        }
        try {
            refresh(organizationId).get(warmTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException unavailable) {
            log.warn("Platform default feedback language is not available yet: {}",
                    unavailable.getClass().getSimpleName());
        }
    }

    /** Stops the owned refresh thread. */
    @PreDestroy
    void shutdown() {
        ownedExecutor.ifPresent(ExecutorService::shutdownNow);
    }

    private CompletableFuture<Void> refresh(UUID organizationId) {
        UUID key = keyOf(organizationId);
        CompletableFuture<Void> mine = new CompletableFuture<>();
        CompletableFuture<Void> running = inFlight.putIfAbsent(key, mine);
        if (running != null) {
            return running;
        }
        try {
            refresher.execute(() -> {
                try {
                    read(organizationId, key);
                } finally {
                    inFlight.remove(key);
                    mine.complete(null);
                }
            });
        } catch (RejectedExecutionException rejected) {
            inFlight.remove(key);
            mine.complete(null);
        }
        return mine;
    }

    private void read(UUID organizationId, UUID key) {
        Instant now = clock.instant();
        OrganizationParameterReader reader = parameters.getIfAvailable();
        if (reader == null) {
            // No Backoffice client in this deployment: the platform default is Spanish.
            cache.put(key, new Entry(FeedbackLanguageResolver.FALLBACK_LANGUAGE, now.plus(ttl)));
            return;
        }
        String value = null;
        try {
            value = reader.getOptionalString(organizationId, FeedbackLanguageResolver.PLATFORM_DEFAULT_LANGUAGE_KEY)
                    .flatMap(FeedbackLanguageResolver::normalize).orElse(null);
        } catch (RuntimeException failure) {
            log.warn("Platform default feedback language could not be read: {}", failure.getClass().getSimpleName());
        }
        if (value != null) {
            cache.put(key, new Entry(value, now.plus(ttl)));
            return;
        }
        Entry previous = cache.get(key);
        String kept = previous == null ? FeedbackLanguageResolver.FALLBACK_LANGUAGE : previous.language();
        cache.put(key, new Entry(kept, now.plus(retryAfterFailure)));
    }

    private static UUID keyOf(UUID organizationId) {
        return organizationId == null ? NO_ORGANIZATION : organizationId;
    }

    private static Duration requirePositive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("app.parameters.http." + name + " must be a positive duration");
        }
        return value;
    }

    private static ExecutorService newExecutor() {
        return Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "platform-language-refresh");
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * Cached value and the instant it stops being fresh.
     * @param language normalized language
     * @param expiresAt instant after which a refresh is started
     */
    private record Entry(String language, Instant expiresAt) {

        boolean freshAt(Instant instant) {
            return instant.isBefore(expiresAt);
        }
    }
}
