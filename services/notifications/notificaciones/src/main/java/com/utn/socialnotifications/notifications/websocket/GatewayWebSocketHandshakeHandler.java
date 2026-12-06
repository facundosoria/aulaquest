package com.utn.socialnotifications.notifications.websocket;

import java.security.Principal;
import java.util.Map;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

/**
 * Binds the gateway-authenticated principal to Spring's WebSocket user destinations.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class GatewayWebSocketHandshakeHandler extends DefaultHandshakeHandler {

    @Override
    protected Principal determineUser(final ServerHttpRequest request,
                                      final WebSocketHandler wsHandler,
                                      final Map<String, Object> attributes) {
        Object principal = attributes.get(GatewayWebSocketHandshakeInterceptor.PRINCIPAL_ATTRIBUTE);
        return principal instanceof Principal userPrincipal ? userPrincipal : null;
    }
}
