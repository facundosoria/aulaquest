package com.utn.socialnotifications.notifications.channels.webpush;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service managing user browser push subscriptions for W3C WebPush.
 */
@Service
public class WebPushSubscriptionService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WebPushSubscriptionService.class);

    /** Subscription storage. */
    private final WebPushSubscriptionRepository repository;

    /** WebPush properties holding VAPID keys. */
    private final WebPushProperties properties;

    /**
     * Creates the WebPush subscription service.
     *
     * @param props WebPush configuration properties.
     * @param repo persisted subscription repository.
     */
    public WebPushSubscriptionService(final WebPushProperties props, final WebPushSubscriptionRepository repo) {
        this.properties = Objects.requireNonNull(props, "props is required");
        this.repository = Objects.requireNonNull(repo, "repo is required");
    }

    /**
     * Registers or updates a browser WebPush subscription for a user.
     *
     * @param userId user identifier.
     * @param request subscription payload from browser service worker.
     * @return created or updated subscription view.
     */
    @Transactional
    public WebPushSubscriptionView subscribe(final UUID userId, final WebPushSubscriptionRequest request) {
        Objects.requireNonNull(userId, "userId is required");
        Objects.requireNonNull(request, "request is required");

        Instant now = Instant.now();
        WebPushSubscriptionEntity entity = repository.findByUserIdAndEndpoint(userId, request.endpoint())
                .map(existing -> {
                    existing.refresh(request.keys(), request.userAgent(), now);
                    return existing;
                })
                .orElseGet(() -> new WebPushSubscriptionEntity(
                        UUID.randomUUID(), userId, request.endpoint(), request.keys(), request.userAgent(), now));

        WebPushSubscriptionEntity saved = repository.save(entity);
        LOGGER.info("Registered WebPush subscription id={} for user={}", saved.getId(), userId);
        return toView(saved);
    }

    /**
     * Deactivates or removes a WebPush subscription by endpoint.
     *
     * @param userId user identifier.
     * @param endpoint browser push service endpoint.
     * @return true if a subscription was removed; false otherwise.
     */
    @Transactional
    public boolean unsubscribe(final UUID userId, final String endpoint) {
        Objects.requireNonNull(userId, "userId is required");
        if (endpoint == null) {
            return false;
        }

        boolean removed = repository.deleteByUserIdAndEndpoint(userId, endpoint) > 0;
        if (removed) {
            LOGGER.info("Unsubscribed WebPush endpoint for user={}", userId);
        }
        return removed;
    }

    /**
     * Retrieves all active subscriptions for a given user.
     *
     * @param userId user identifier.
     * @return unmodifiable list of user subscriptions.
     */
    @Transactional(readOnly = true)
    public List<WebPushSubscriptionView> getSubscriptions(final UUID userId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        return repository.findByUserIdOrderByCreatedAtAsc(userId).stream()
                .map(WebPushSubscriptionService::toView)
                .toList();
    }

    /**
     * Looks up cryptographic keys for a subscription.
     *
     * @param subscriptionId subscription identifier.
     * @return cryptographic keys if found, or empty.
     */
    @Transactional(readOnly = true)
    public Optional<WebPushKeys> getKeys(final UUID subscriptionId) {
        if (subscriptionId == null) {
            return Optional.empty();
        }
        return repository.findById(subscriptionId).map(WebPushSubscriptionEntity::toKeys);
    }

    /**
     * Returns the server VAPID public key.
     *
     * @return public key string.
     */
    public String getVapidPublicKey() {
        return properties.getVapidPublicKey();
    }

    /**
     * Checks if WebPush channel is enabled in configuration.
     *
     * @return true if enabled.
     */
    public boolean isEnabled() {
        return properties.isEnabled();
    }

    private static WebPushSubscriptionView toView(final WebPushSubscriptionEntity entity) {
        return new WebPushSubscriptionView(
                entity.getId(),
                entity.getUserId(),
                entity.getEndpoint(),
                entity.getUserAgent(),
                entity.getCreatedAt(),
                true
        );
    }
}
