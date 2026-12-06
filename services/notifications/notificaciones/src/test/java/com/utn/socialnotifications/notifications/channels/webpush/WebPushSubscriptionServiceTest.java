package com.utn.socialnotifications.notifications.channels.webpush;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WebPushSubscriptionServiceTest {

    private WebPushProperties properties;
    private WebPushSubscriptionService service;

    @BeforeEach
    void setUp() {
        properties = new WebPushProperties();
        properties.setVapidPublicKey("test-public-key");
        service = new WebPushSubscriptionService(properties, InMemoryWebPushSubscriptionRepository.create());
    }

    @Test
    void subscribesNewBrowserEndpointAndStoresKeys() {
        UUID userId = UUID.randomUUID();
        WebPushKeys keys = new WebPushKeys("p256-key", "auth-secret");
        WebPushSubscriptionRequest request = new WebPushSubscriptionRequest("https://push.example.com/sub/1", keys, "Chrome");

        WebPushSubscriptionView view = service.subscribe(userId, request);

        assertNotNull(view.id());
        assertEquals(userId, view.userId());
        assertEquals("https://push.example.com/sub/1", view.endpoint());
        assertEquals("Chrome", view.userAgent());
        assertTrue(view.active());

        assertTrue(service.getKeys(view.id()).isPresent());
        assertEquals("auth-secret", service.getKeys(view.id()).get().auth());

        List<WebPushSubscriptionView> userSubs = service.getSubscriptions(userId);
        assertEquals(1, userSubs.size());
    }

    @Test
    void updatingExistingEndpointDoesNotDuplicate() {
        UUID userId = UUID.randomUUID();
        WebPushKeys keys1 = new WebPushKeys("k1", "a1");
        WebPushSubscriptionRequest req1 = new WebPushSubscriptionRequest("https://push.example.com/same", keys1, "OldAgent");
        service.subscribe(userId, req1);

        WebPushKeys keys2 = new WebPushKeys("k2", "a2");
        WebPushSubscriptionRequest req2 = new WebPushSubscriptionRequest("https://push.example.com/same", keys2, "NewAgent");
        WebPushSubscriptionView updated = service.subscribe(userId, req2);

        List<WebPushSubscriptionView> userSubs = service.getSubscriptions(userId);
        assertEquals(1, userSubs.size());
        assertEquals("NewAgent", userSubs.get(0).userAgent());
        assertEquals("a2", service.getKeys(updated.id()).orElseThrow().auth());
    }

    @Test
    void unsubscribesEndpointSuccessfully() {
        UUID userId = UUID.randomUUID();
        WebPushKeys keys = new WebPushKeys("k", "a");
        WebPushSubscriptionRequest req = new WebPushSubscriptionRequest("https://push.example.com/endpoint", keys, "Firefox");
        WebPushSubscriptionView view = service.subscribe(userId, req);

        boolean removed = service.unsubscribe(userId, "https://push.example.com/endpoint");
        assertTrue(removed);

        List<WebPushSubscriptionView> userSubs = service.getSubscriptions(userId);
        assertTrue(userSubs.isEmpty());
        assertFalse(service.getKeys(view.id()).isPresent());

        // Unsubscribing again returns false
        assertFalse(service.unsubscribe(userId, "https://push.example.com/endpoint"));
    }

    @Test
    void returnsConfiguredVapidPublicKey() {
        assertEquals("test-public-key", service.getVapidPublicKey());
        assertTrue(service.isEnabled());
    }
}
