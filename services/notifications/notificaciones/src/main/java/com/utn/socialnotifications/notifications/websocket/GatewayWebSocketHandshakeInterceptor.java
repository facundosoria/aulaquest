package com.utn.socialnotifications.notifications.websocket;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Authenticates WebSocket handshakes using the trusted identity headers injected by the gateway.
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class GatewayWebSocketHandshakeInterceptor implements HandshakeInterceptor {

    /** Attribute containing the authenticated principal for the handshake handler. */
    public static final String PRINCIPAL_ATTRIBUTE = "gatewayWebSocketPrincipal";

    @Override
    public boolean beforeHandshake(final ServerHttpRequest request,
                                   final ServerHttpResponse response,
                                   final WebSocketHandler wsHandler,
                                   final Map<String, Object> attributes) {
        final HttpHeaders headers = request.getHeaders();
        final String principalType = headers.getFirst(IdentityHeaders.PRINCIPAL_TYPE);
        final String userId = headers.getFirst(IdentityHeaders.USER_ID);
        if (!"user".equals(principalType) || !isUuid(userId)) {
            return false;
        }
        attributes.put(PRINCIPAL_ATTRIBUTE,
                new GatewayWebSocketPrincipal(userId, new GatewayPrincipal(principalType, userId)));
        return true;
    }

    @Override
    public void afterHandshake(final ServerHttpRequest request,
                               final ServerHttpResponse response,
                               final WebSocketHandler wsHandler,
                               final Exception exception) {
        // Nothing to clean up.
    }

    private boolean isUuid(final String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        try {
            UUID.fromString(value);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
