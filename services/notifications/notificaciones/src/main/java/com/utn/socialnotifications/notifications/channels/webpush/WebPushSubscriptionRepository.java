package com.utn.socialnotifications.notifications.channels.webpush;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Persisted WebPush browser subscriptions.
 */
public interface WebPushSubscriptionRepository extends JpaRepository<WebPushSubscriptionEntity, UUID> {

    /**
     * Finds a user's subscription for an endpoint.
     *
     * @param userId user identifier.
     * @param endpoint push service endpoint.
     * @return the row, if any.
     */
    Optional<WebPushSubscriptionEntity> findByUserIdAndEndpoint(UUID userId, String endpoint);

    /**
     * Lists a user's subscriptions oldest first.
     *
     * @param userId user identifier.
     * @return the user's rows.
     */
    List<WebPushSubscriptionEntity> findByUserIdOrderByCreatedAtAsc(UUID userId);

    /**
     * Deletes a user's subscription for an endpoint.
     *
     * @param userId user identifier.
     * @param endpoint push service endpoint.
     * @return number of deleted rows.
     */
    long deleteByUserIdAndEndpoint(UUID userId, String endpoint);
}
