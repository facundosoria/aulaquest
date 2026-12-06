package com.utn.socialnotifications.chat.websocket;

import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.ErrorTypes;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import com.utn.socialnotifications.common.web.Problems;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Resolves who is connecting from the identity headers the gateway injects on the upgrade.
 *
 * <p>This is decision D2, settled the way the gateway already works: the person's token travels in
 * the {@code fu_at} cookie, so it reaches the upgrade without the client doing anything, and the
 * gateway turns it into the same {@code X-*} headers every REST call already carries. That is why
 * there is no one-time ticket endpoint here: the browser's WebSocket API cannot send headers, but it
 * does send cookies, and the header is produced on the other side of the gateway.</p>
 *
 * <p>An upgrade without a usable identity is rejected here, before Spring creates a session, which
 * is the half of CA2 that asks for no session resources to be assigned. The status is set
 * explicitly: aborting a handshake answers 403 by default, and the criterion names 401.</p>
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class GatewayHandshakeInterceptor implements HandshakeInterceptor {

    /** Attribute carrying the resolved user id from the handshake to the principal. */
    public static final String USER_ID_ATTRIBUTE = "chatWebSocketUserId";

    /** Logger for a 401 body that could not be written. */
    private static final Logger LOG = LoggerFactory.getLogger(GatewayHandshakeInterceptor.class);

    @Override
    public boolean beforeHandshake(final ServerHttpRequest request,
                                   final ServerHttpResponse response,
                                   final WebSocketHandler wsHandler,
                                   final Map<String, Object> attributes) {
        final HttpHeaders headers = request.getHeaders();
        final String principalType = headers.getFirst(IdentityHeaders.PRINCIPAL_TYPE);
        final String userId = headers.getFirst(IdentityHeaders.USER_ID);
        if (!IdentityHeaders.USER_PRINCIPAL_TYPE.equals(principalType) || !isUuid(userId)) {
            reject(request, response);
            return false;
        }
        attributes.put(USER_ID_ATTRIBUTE, userId);
        return true;
    }

    @Override
    public void afterHandshake(final ServerHttpRequest request,
                               final ServerHttpResponse response,
                               final WebSocketHandler wsHandler,
                               final Exception exception) {
        // Nothing to release: the only thing this interceptor allocates is the attribute above.
    }

    /**
     * Answers 401 with the common contract body. The status is what matters for the browser, so a
     * body that cannot be written is only logged.
     *
     * @param request upgrade request.
     * @param response upgrade response.
     */
    private void reject(final ServerHttpRequest request, final ServerHttpResponse response) {
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        ProblemDetail problem = Problems.of(HttpStatus.UNAUTHORIZED, NotificationsErrorCode.UNAUTHENTICATED)
                .type(ErrorTypes.NOT_AUTHENTICATED)
                .title("Not authenticated")
                .detail("The request carries no valid identity headers.")
                .build(request.getURI().getPath(), request.getHeaders().getFirst(Problems.REQUEST_ID_HEADER));
        try {
            response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
            response.getBody().write(Problems.toJson(problem));
        } catch (IOException ex) {
            LOG.debug("Could not write the 401 body of a rejected upgrade", ex);
        }
    }

    /**
     * Answers whether a header value is a usable user identifier.
     *
     * @param value raw header value.
     * @return true when the value is a UUID.
     */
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
