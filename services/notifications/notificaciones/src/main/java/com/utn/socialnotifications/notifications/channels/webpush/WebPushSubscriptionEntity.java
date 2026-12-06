package com.utn.socialnotifications.notifications.channels.webpush;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Persisted browser WebPush subscription of a user.
 */
@Entity
@Table(name = "web_push_subscriptions")
public class WebPushSubscriptionEntity {

    /** Row identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Owner user identifier. */
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** Push service endpoint URL. */
    @Column(name = "endpoint", nullable = false, updatable = false, columnDefinition = "text")
    private String endpoint;

    /** Client P-256 public key. */
    @Column(name = "p256dh", nullable = false, columnDefinition = "text")
    private String p256dh;

    /** Client authentication secret. */
    @Column(name = "auth", nullable = false, columnDefinition = "text")
    private String auth;

    /** Browser or device user agent. */
    @Column(name = "user_agent", columnDefinition = "text")
    private String userAgent;

    /** Registration moment. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /**
     * Required by JPA.
     */
    protected WebPushSubscriptionEntity() {
        // Required by JPA.
    }

    /**
     * Creates a subscription row.
     *
     * @param rowId row identifier.
     * @param user owner user identifier.
     * @param url push service endpoint.
     * @param keys client keys.
     * @param agent browser user agent, may be null.
     * @param created registration moment.
     */
    public WebPushSubscriptionEntity(final UUID rowId, final UUID user, final String url,
                                     final WebPushKeys keys, final String agent, final Instant created) {
        this.id = rowId;
        this.userId = user;
        this.endpoint = url;
        this.p256dh = keys.p256dh();
        this.auth = keys.auth();
        this.userAgent = agent;
        this.createdAt = created;
    }

    /**
     * Gets the row identifier.
     *
     * @return subscription identifier.
     */
    public UUID getId() {
        return id;
    }

    /**
     * Gets the owner.
     *
     * @return user identifier.
     */
    public UUID getUserId() {
        return userId;
    }

    /**
     * Gets the endpoint.
     *
     * @return push service URL.
     */
    public String getEndpoint() {
        return endpoint;
    }

    /**
     * Gets the user agent.
     *
     * @return user agent, or null.
     */
    public String getUserAgent() {
        return userAgent;
    }

    /**
     * Gets the registration moment.
     *
     * @return creation instant.
     */
    public Instant getCreatedAt() {
        return createdAt;
    }

    /**
     * Gets the client keys.
     *
     * @return cryptographic keys.
     */
    public WebPushKeys toKeys() {
        return new WebPushKeys(p256dh, auth);
    }

    /**
     * Replaces keys, agent and registration moment for a re-subscription of the same endpoint.
     *
     * @param keys new client keys.
     * @param agent new user agent.
     * @param created new registration moment.
     */
    public void refresh(final WebPushKeys keys, final String agent, final Instant created) {
        this.p256dh = keys.p256dh();
        this.auth = keys.auth();
        this.userAgent = agent;
        this.createdAt = created;
    }
}
