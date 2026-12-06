package com.utn.socialnotifications.notifications.websocket;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.StompWebSocketEndpointRegistration;

/**
 * The STOMP endpoint has to hang from the API prefix: the gateway only routes {@code /api/{name}/**}
 * and nginx only forwards {@code /api/}, so a path outside it cannot be reached from a browser.
 */
class NotificationWebSocketConfigTest {

    private GatewayWebSocketHandshakeInterceptor interceptor;
    private GatewayWebSocketHandshakeHandler handler;
    private StompEndpointRegistry registry;

    @BeforeEach
    void setUp() {
        interceptor = mock(GatewayWebSocketHandshakeInterceptor.class);
        handler = mock(GatewayWebSocketHandshakeHandler.class);
        registry = mock(StompEndpointRegistry.class);
        when(registry.addEndpoint(anyString())).thenReturn(mock(StompWebSocketEndpointRegistration.class, RETURNS_SELF));
    }

    @Test
    void theEndpointHangsFromTheApiPrefixSoTheGatewayCanRouteIt() {
        new NotificationWebSocketConfig(interceptor, handler, "/api/notifications").registerStompEndpoints(registry);

        verify(registry).addEndpoint("/api/notifications/ws");
    }

    @Test
    void theOldPathThatNothingCouldRouteIsGone() {
        new NotificationWebSocketConfig(interceptor, handler, "/api/notifications").registerStompEndpoints(registry);

        verify(registry, never()).addEndpoint("/ws/notifications");
    }

    @Test
    void theEndpointFollowsTheConfiguredPrefix() {
        new NotificationWebSocketConfig(interceptor, handler, "/api/v9/notifications").registerStompEndpoints(registry);

        verify(registry).addEndpoint("/api/v9/notifications/ws");
    }
}
