package com.utn.socialnotifications.notifications.websocket;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * STOMP endpoint for authenticated realtime notification delivery.
 *
 * <p>The endpoint is derived from the module's API prefix, never written as a literal, so it lands on
 * {@code /api/notifications/ws}. A path outside {@code /api/} cannot be reached from a browser: nginx
 * only forwards {@code /api/}, and the gateway routes {@code /api/{name}/**} without rewriting the
 * path. The chat transport does the same ({@code /api/notifications/chat/ws}).</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSocketMessageBroker
@Order(0)
@SuppressWarnings("PMD.CommentSize")
public final class NotificationWebSocketConfig implements WebSocketMessageBrokerConfigurer {

    /** Gateway identity handshake interceptor. */
    private final GatewayWebSocketHandshakeInterceptor handshakeInterceptor;

    /** Handshake principal resolver. */
    private final GatewayWebSocketHandshakeHandler handshakeHandler;

    /** STOMP endpoint path. */
    private final String endpoint;

    /**
     * Creates the WebSocket config.
     *
     * @param interceptor gateway identity interceptor.
     * @param handler gateway principal handshake handler.
     * @param privatePath the module's private API prefix, the same one the controllers hang from.
     */
    public NotificationWebSocketConfig(final GatewayWebSocketHandshakeInterceptor interceptor,
                                       final GatewayWebSocketHandshakeHandler handler,
                                       @Value("${app.api.private-path:/api/notifications}") final String privatePath) {
        this.handshakeInterceptor = interceptor;
        this.handshakeHandler = handler;
        this.endpoint = privatePath + "/ws";
    }

    @Override
    public void configureMessageBroker(final MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/queue", "/topic");
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void registerStompEndpoints(final StompEndpointRegistry registry) {
        registry.addEndpoint(endpoint)
                .setHandshakeHandler(handshakeHandler)
                .addInterceptors(handshakeInterceptor);
    }
}
