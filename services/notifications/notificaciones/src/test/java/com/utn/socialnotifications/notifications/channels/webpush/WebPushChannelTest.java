package com.utn.socialnotifications.notifications.channels.webpush;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.channels.ChannelPost;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WebPushChannelTest {

    private WebPushProperties properties;
    private WebPushSubscriptionService subscriptionService;
    private WebPushChannel webPushChannel;

    @BeforeEach
    void setUp() {
        properties = new WebPushProperties();
        subscriptionService = new WebPushSubscriptionService(properties, InMemoryWebPushSubscriptionRepository.create());
        webPushChannel = new WebPushChannel(subscriptionService, new ObjectMapper(), null);
    }

    @Test
    void skipsDeliveryWhenUserHasNoSubscriptions() {
        UUID userId = UUID.randomUUID();
        WebPushMessage message = WebPushMessage.of("Title", "Body", "/link");

        ChannelPost post = webPushChannel.send(userId, message);
        assertEquals(ChannelPost.Kind.SKIPPED, post.kind());
    }

    @Test
    void skipsDeliveryWhenWebPushIsDisabled() {
        UUID userId = UUID.randomUUID();
        properties.setEnabled(false);

        subscriptionService.subscribe(userId, new WebPushSubscriptionRequest(
                "mock://endpoint/1", new WebPushKeys("k", "a"), "Agent"
        ));

        WebPushMessage message = WebPushMessage.of("Title", "Body", "/link");
        ChannelPost post = webPushChannel.send(userId, message);
        assertEquals(ChannelPost.Kind.SKIPPED, post.kind());
    }

    @Test
    void deliversToMockEndpointsSuccessfully() {
        UUID userId = UUID.randomUUID();
        subscriptionService.subscribe(userId, new WebPushSubscriptionRequest(
                "mock://device-1", new WebPushKeys("k1", "a1"), "Agent 1"
        ));
        subscriptionService.subscribe(userId, new WebPushSubscriptionRequest(
                "mock://device-2", new WebPushKeys("k2", "a2"), "Agent 2"
        ));

        WebPushMessage message = WebPushMessage.of("Challenge ready", "You got a new challenge!", "/challenges/1");
        ChannelPost post = webPushChannel.send(userId, message);

        assertEquals(ChannelPost.Kind.DELIVERED, post.kind());
    }
}
