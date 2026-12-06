package com.utn.socialnotifications.notifications.templates.cache;

import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.repository.NotificationTemplateRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Cache-aside implementation of {@link ApprovedTemplateResolver} (G02-T10): it reads from the
 * approved-template cache and, on a miss or when Redis is unavailable, falls back to the repository
 * and repopulates the cache. Records a {@code hit}/{@code miss} counter for observability.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class CachedApprovedTemplateResolver implements ApprovedTemplateResolver {

    /** Metric name counting cache hits and misses. */
    private static final String CACHE_METRIC = "notifications.templates.cache";

    /** Approved-template cache. */
    private final ApprovedTemplateCacheService cache;

    /** Persistence port used on a cache miss. */
    private final NotificationTemplateRepository repository;

    /** Metrics registry. */
    private final MeterRegistry meterRegistry;

    /**
     * Creates the resolver.
     *
     * @param cacheService approved-template cache.
     * @param templateRepository template persistence port.
     * @param metrics metrics registry.
     */
    public CachedApprovedTemplateResolver(final ApprovedTemplateCacheService cacheService,
                                          final NotificationTemplateRepository templateRepository,
                                          final MeterRegistry metrics) {
        this.cache = cacheService;
        this.repository = templateRepository;
        this.meterRegistry = metrics;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<NotificationTemplate> findApproved(final String eventType) {
        Optional<NotificationTemplate> cached = cache.get(eventType);
        if (cached.isPresent()) {
            count("hit");
            return cached;
        }
        count("miss");
        Optional<NotificationTemplate> fromRepository = repository.findApprovedByEventType(eventType);
        fromRepository.ifPresent(template -> cache.put(eventType, template));
        return fromRepository;
    }

    /**
     * Increments the cache metric for the given outcome.
     *
     * @param result {@code hit} or {@code miss}.
     */
    private void count(final String result) {
        Counter.builder(CACHE_METRIC)
                .tag("result", result)
                .register(meterRegistry)
                .increment();
    }
}
