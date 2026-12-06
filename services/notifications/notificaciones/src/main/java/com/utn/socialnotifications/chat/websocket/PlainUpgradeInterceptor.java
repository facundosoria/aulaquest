package com.utn.socialnotifications.chat.websocket;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Refuses a plain HTTP request that reaches the native WebSocket endpoint without asking for an
 * upgrade.
 *
 * <p>Spring answers that request with 400 as well, but it logs every one at ERROR
 * ("Handshake failed due to invalid Upgrade header: null"), which is a client mistake and not a
 * server failure. Answering the same 400 here keeps the contract and moves the record to DEBUG.
 * It is registered only on the native endpoint: the SockJS fallback transports are plain HTTP
 * requests by design and must not be refused.</p>
 */
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class PlainUpgradeInterceptor implements HandshakeInterceptor {

    /** Logger for the refused requests. */
    private static final Logger LOG = LoggerFactory.getLogger(PlainUpgradeInterceptor.class);

    /** Value the Upgrade header must carry for a WebSocket handshake. */
    private static final String WEBSOCKET = "websocket";

    @Override
    public boolean beforeHandshake(final ServerHttpRequest request,
                                   final ServerHttpResponse response,
                                   final WebSocketHandler wsHandler,
                                   final Map<String, Object> attributes) {
        final String upgrade = request.getHeaders().getUpgrade();
        if (WEBSOCKET.equalsIgnoreCase(upgrade)) {
            return true;
        }
        LOG.debug("Refused a request to {} that does not ask for a WebSocket upgrade", request.getURI().getPath());
        response.setStatusCode(HttpStatus.BAD_REQUEST);
        return false;
    }

    @Override
    public void afterHandshake(final ServerHttpRequest request,
                               final ServerHttpResponse response,
                               final WebSocketHandler wsHandler,
                               final Exception exception) {
        // Nothing to release: this interceptor allocates nothing.
    }
}
