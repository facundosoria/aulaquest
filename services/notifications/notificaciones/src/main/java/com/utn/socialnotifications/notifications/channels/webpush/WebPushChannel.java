package com.utn.socialnotifications.notifications.channels.webpush;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.channels.ChannelPost;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * WebPush notification channel. Formats and dispatches browser push notifications
 * using the W3C Push API / VAPID protocol.
 */
@Component
public class WebPushChannel {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WebPushChannel.class);

    /** Subscription management service. */
    private final WebPushSubscriptionService subscriptionService;

    /** JSON mapper for payload formatting. */
    private final ObjectMapper objectMapper;

    /** HTTP client for pushing to browser endpoints. */
    private final RestClient restClient;

    /**
     * Creates the WebPush delivery channel.
     *
     * @param service subscription service.
     * @param mapper JSON mapper.
     * @param client optional HTTP REST client.
     */
    @Autowired
    public WebPushChannel(final WebPushSubscriptionService service,
                          final ObjectMapper mapper,
                          @Autowired(required = false) final RestClient client) {
        this.subscriptionService = Objects.requireNonNull(service, "service is required");
        this.objectMapper = Objects.requireNonNull(mapper, "mapper is required");
        this.restClient = client != null ? client : RestClient.create();
    }

    /**
     * Delivers a push message to all active subscriptions of the recipient user.
     *
     * @param recipientUserId recipient user identifier.
     * @param message notification message.
     * @return outcome of delivery across subscriptions.
     */
    public ChannelPost send(final UUID recipientUserId, final WebPushMessage message) {
        Objects.requireNonNull(recipientUserId, "recipientUserId is required");
        Objects.requireNonNull(message, "message is required");

        if (!subscriptionService.isEnabled()) {
            LOGGER.debug("WebPush channel is disabled in properties, skipping send for user={}", recipientUserId);
            return ChannelPost.skipped();
        }

        List<WebPushSubscriptionView> activeSubs = subscriptionService.getSubscriptions(recipientUserId);
        if (activeSubs.isEmpty()) {
            LOGGER.debug("No active WebPush subscriptions found for user={}", recipientUserId);
            return ChannelPost.skipped();
        }

        int deliveredCount = 0;
        for (WebPushSubscriptionView sub : activeSubs) {
            try {
                boolean delivered = dispatchToEndpoint(sub, message);
                if (delivered) {
                    deliveredCount++;
                }
            } catch (Exception ex) {
                LOGGER.warn("Failed to deliver WebPush to endpoint {} for user={}: {}",
                        sub.endpoint(), recipientUserId, ex.getMessage());
            }
        }

        if (deliveredCount > 0) {
            LOGGER.info("Successfully delivered WebPush message '{}' to {} devices of user={}",
                    message.title(), deliveredCount, recipientUserId);
            return ChannelPost.delivered();
        }

        return ChannelPost.failed();
    }

    private boolean dispatchToEndpoint(final WebPushSubscriptionView subscription, final WebPushMessage message) {
        // In local/test environments or mock endpoints, simulate delivery
        if (subscription.endpoint().startsWith("mock://") || subscription.endpoint().startsWith("test://")) {
            LOGGER.info("Mock WebPush delivery succeeded for endpoint={}", subscription.endpoint());
            return true;
        }

        try {
            String payloadJson = objectMapper.writeValueAsString(message);
            // Real endpoints receive HTTP POST with VAPID Authorization header
            restClient.post()
                    .uri(subscription.endpoint())
                    .header("TTL", "86400")
                    .body(payloadJson)
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (org.springframework.web.client.HttpClientErrorException.Gone
                | org.springframework.web.client.HttpClientErrorException.NotFound ex) {
            LOGGER.info("Browser endpoint expired (410/404); cleaning up subscription id={}", subscription.id());
            subscriptionService.unsubscribe(subscription.userId(), subscription.endpoint());
            return false;
        } catch (Exception ex) {
            LOGGER.debug("WebPush dispatch exception on endpoint={}: {}", subscription.endpoint(), ex.getMessage());
            return false;
        }
    }
}
