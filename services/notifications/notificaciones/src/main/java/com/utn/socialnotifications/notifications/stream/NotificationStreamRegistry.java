package com.utn.socialnotifications.notifications.stream;

import com.utn.socialnotifications.common.web.ApiException;
import java.io.IOException;
import java.util.Deque;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.function.LongFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Open server-sent connections for the notification bell, keyed by user.
 *
 * <p><strong>Node-local design.</strong> Every open {@link SseEmitter} lives in an in-memory
 * {@link Map} on the JVM instance that accepted the connection: fine for the current modular
 * monolith, since one instance owns every connection and {@link #sendEvent} writes to it directly
 * with no network hop.
 *
 * <p>This does not scale horizontally as-is: a change published on one node never reaches a
 * client streaming from another node. Scaling out means fanning events through a shared broker —
 * Redis Pub/Sub is the natural fit, since Redis already backs the unread-count cache — with each
 * node subscribing and replaying into its own {@link #emitters}. That change stays isolated to
 * this class.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class NotificationStreamRegistry {

    /** Logger for a dropped client connection. */
    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationStreamRegistry.class);

    /** Name of the first event written when a client connects. */
    private static final String CONNECTED_EVENT = "connected";

    /** Body of the connection event. */
    private static final String CONNECTED_BODY = "ok";

    /** SSE keep-alive comment body. */
    private static final String HEARTBEAT_COMMENT = "keep-alive";

    /** Fallback maximum active emitters per user when properties value is non-positive. */
    private static final int DEFAULT_MAX_EMITTERS = 5;

    /** Live emitters per organization and user. Several tabs can share one key, oldest first. */
    private final Map<StreamKey, ConcurrentLinkedDeque<SseEmitter>> emitters = new ConcurrentHashMap<>();
    /** Organizations suspended by the Users lifecycle stream on this node. */
    private final Set<UUID> suspendedOrganizations = ConcurrentHashMap.newKeySet();

    /** Durable copy of the suspended organizations; null only in isolated unit tests. */
    private final SuspendedOrganizationRepository suspensions;

    /** Connection timeout and heartbeat period. */
    private final NotificationStreamProperties properties;

    /** Builds each connection. Production uses a plain {@link SseEmitter}. */
    private final LongFunction<SseEmitter> emitterFactory;

    /**
     * Creates the registry.
     *
     * @param streamProperties connection timeout and heartbeat period.
     * @param suspensionRecord durable record of the organizations Users suspended.
     */
    @Autowired
    public NotificationStreamRegistry(final NotificationStreamProperties streamProperties,
                                      final SuspendedOrganizationRepository suspensionRecord) {
        this(streamProperties, timeout -> new SseEmitter(timeout), suspensionRecord);
    }

    /**
     * Creates the registry with an emitter factory used by tests.
     *
     * @param streamProperties connection timeout and heartbeat period.
     * @param streamEmitters factory of emitters.
     */
    NotificationStreamRegistry(final NotificationStreamProperties streamProperties,
                               final LongFunction<SseEmitter> streamEmitters) {
        this(streamProperties, streamEmitters, null);
    }

    /**
     * Creates the registry with an emitter factory and a durable suspension record.
     *
     * @param streamProperties connection timeout and heartbeat period.
     * @param streamEmitters factory of emitters.
     * @param suspensionRecord durable record of the organizations Users suspended, or null.
     */
    NotificationStreamRegistry(final NotificationStreamProperties streamProperties,
                               final LongFunction<SseEmitter> streamEmitters,
                               final SuspendedOrganizationRepository suspensionRecord) {
        this.properties = streamProperties;
        this.emitterFactory = streamEmitters;
        this.suspensions = suspensionRecord;
    }

    /**
     * Opens a stream only for the requested organization and user.
     *
     * @param organizationId caller organization from the gateway.
     * @param userId owner user identifier.
     * @return the emitter the controller returns to the client.
     */
    public SseEmitter subscribe(final UUID organizationId, final UUID userId) {
        if (organizationId == null || isSuspended(organizationId)) {
            throw ApiException.userNotificationNotFound();
        }
        StreamKey key = new StreamKey(organizationId, userId);
        SseEmitter emitter = emitterFactory.apply(properties.timeout());
        register(key, emitter);
        emitter.onCompletion(() -> remove(key, emitter));
        emitter.onError(error -> remove(key, emitter));
        emitter.onTimeout(() -> {
            remove(key, emitter);
            emitter.complete();
        });
        sendQuietly(key, emitter, SseEmitter.event().name(CONNECTED_EVENT).data(CONNECTED_BODY));
        return emitter;
    }

    /**
     * Writes one event to the user's streams in one organization.
     *
     * @param organizationId event organization.
     * @param userId owner user identifier.
     * @param event committed bell change.
     */
    public void sendEvent(final UUID organizationId, final UUID userId, final NotificationStreamEvent event) {
        StreamKey key = new StreamKey(organizationId, userId);
        Deque<SseEmitter> subscriptions = emitters.get(key);
        if (subscriptions == null) {
            return;
        }
        for (SseEmitter emitter : subscriptions) {
            sendQuietly(key, emitter, SseEmitter.event().name(event.type().name()).data(event));
        }
    }

    /**
     * Tells whether new streams are blocked for the organization: this node saw the suspension, or the
     * durable record (written by whichever node consumed the event, and surviving restarts) has it.
     *
     * @param organizationId organization asking for a stream.
     * @return true when the organization is suspended.
     */
    private boolean isSuspended(final UUID organizationId) {
        return suspendedOrganizations.contains(organizationId)
                || suspensions != null && suspensions.existsById(organizationId);
    }

    /**
     * Closes every stream for a suspended organization and blocks new streams until reactivation.
     * The suspension is also stored, so it outlives a restart.
     *
     * @param organizationId suspended organization.
     * @param sourceEventId event that reported the suspension, possibly null.
     */
    public synchronized void suspendOrganization(final UUID organizationId, final UUID sourceEventId) {
        if (organizationId != null && suspensions != null && !suspensions.existsById(organizationId)) {
            suspensions.save(new SuspendedOrganization(organizationId, java.time.Instant.now(), sourceEventId));
        }
        suspendOrganization(organizationId);
    }

    /**
     * Closes every stream for a suspended organization and blocks new streams until reactivation.
     *
     * @param organizationId suspended organization.
     */
    public synchronized void suspendOrganization(final UUID organizationId) {
        if (organizationId == null) {
            return;
        }
        suspendedOrganizations.add(organizationId);
        emitters.entrySet().stream()
                .filter(entry -> organizationId.equals(entry.getKey().organizationId()))
                .toList()
                .forEach(entry -> {
                    emitters.remove(entry.getKey(), entry.getValue());
                    entry.getValue().forEach(SseEmitter::complete);
                });
    }

    /**
     * Allows new streams after Users confirms that an organization was reactivated.
     *
     * @param organizationId reactivated organization.
     */
    public synchronized void reactivateOrganization(final UUID organizationId) {
        if (organizationId != null) {
            suspendedOrganizations.remove(organizationId);
            if (suspensions != null) {
                suspensions.deleteById(organizationId);
            }
        }
    }

    /**
     * Writes a keep-alive comment so proxies keep the connection open.
     */
    @Scheduled(fixedRateString = "${app.notifications.stream.heartbeat-interval:25000}")
    public void heartbeat() {
        emitters.forEach((key, subscriptions) -> {
            for (SseEmitter emitter : subscriptions) {
                sendQuietly(key, emitter, SseEmitter.event().comment(HEARTBEAT_COMMENT));
            }
        });
    }

    /**
     * Tracks an emitter until it completes, fails or times out.
     *
     * @param key organization and owner identifying the stream group.
     * @param emitter connection to track.
     */
    private void register(final StreamKey key, final SseEmitter emitter) {
        ConcurrentLinkedDeque<SseEmitter> subscriptions = emitters.computeIfAbsent(key, this::emptyQueue);
        synchronized (subscriptions) {
            int max = properties.maxEmittersPerUser() > 0 ? properties.maxEmittersPerUser() : DEFAULT_MAX_EMITTERS;
            while (subscriptions.size() >= max) {
                SseEmitter oldest = subscriptions.pollFirst();
                if (oldest != null) {
                    try {
                        oldest.complete();
                        LOGGER.info("Evicted oldest SSE connection for organization={} user={} due to concurrency limit",
                                key.organizationId(), key.userId());
                    } catch (Exception ex) {
                        LOGGER.debug("Error completing evicted SSE emitter", ex);
                    }
                } else {
                    break;
                }
            }
            subscriptions.addLast(emitter);
        }
    }

    /**
     * Supplies the queue used the first time an organization and user connect.
     *
     * @param key organization and owner identifying the stream group.
     * @return an empty, thread-safe deque.
     */
    private ConcurrentLinkedDeque<SseEmitter> emptyQueue(final StreamKey key) {
        Objects.requireNonNull(key.userId(), "userId is required");
        Objects.requireNonNull(key.organizationId(), "organizationId is required");
        return new ConcurrentLinkedDeque<>();
    }

    /**
     * Drops one connection. Safe to call more than once for the same emitter.
     *
     * @param key organization and owner identifying the stream group.
     * @param emitter connection to drop.
     */
    private void remove(final StreamKey key, final SseEmitter emitter) {
        ConcurrentLinkedDeque<SseEmitter> subscriptions = emitters.get(key);
        if (subscriptions == null) {
            return;
        }
        subscriptions.remove(emitter);
        if (subscriptions.isEmpty()) {
            emitters.remove(key, subscriptions);
        }
    }

    /**
     * Writes one frame and drops the connection when the client is already gone.
     *
     * @param key organization and owner identifying the stream group.
     * @param emitter connection to write.
     * @param frame event or comment to write.
     */
    private void sendQuietly(final StreamKey key, final SseEmitter emitter,
                             final SseEmitter.SseEventBuilder frame) {
        try {
            emitter.send(frame);
        } catch (IOException | IllegalStateException ex) {
            LOGGER.debug("Dropping notification stream for organization={} user={}",
                    key.organizationId(), key.userId(), ex);
            remove(key, emitter);
        }
    }

    private record StreamKey(UUID organizationId, UUID userId) {
    }
}
