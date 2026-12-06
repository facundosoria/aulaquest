package com.utn.socialnotifications.notifications.websocket;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.security.IdentityHeaders;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;

class GatewayWebSocketHandshakeInterceptorTest {

    private final GatewayWebSocketHandshakeInterceptor interceptor = new GatewayWebSocketHandshakeInterceptor();

    @Test
    void acceptsGatewayUserIdentityHeaders() {
        UUID userId = UUID.randomUUID();
        Map<String, Object> attributes = new HashMap<>();

        boolean accepted = interceptor.beforeHandshake(request("user", userId.toString()), mock(ServerHttpResponse.class),
                mock(WebSocketHandler.class), attributes);

        assertTrue(accepted);
        assertTrue(attributes.get(GatewayWebSocketHandshakeInterceptor.PRINCIPAL_ATTRIBUTE)
                instanceof GatewayWebSocketPrincipal);
    }

    @Test
    void rejectsMissingOrServiceIdentity() {
        assertFalse(interceptor.beforeHandshake(request(null, null), mock(ServerHttpResponse.class),
                mock(WebSocketHandler.class), new HashMap<>()));
        assertFalse(interceptor.beforeHandshake(request("service", UUID.randomUUID().toString()),
                mock(ServerHttpResponse.class), mock(WebSocketHandler.class), new HashMap<>()));
    }

    private ServerHttpRequest request(final String principalType, final String userId) {
        ServerHttpRequest request = mock(ServerHttpRequest.class);
        HttpHeaders headers = new HttpHeaders();
        if (principalType != null) {
            headers.add(IdentityHeaders.PRINCIPAL_TYPE, principalType);
        }
        if (userId != null) {
            headers.add(IdentityHeaders.USER_ID, userId);
        }
        when(request.getHeaders()).thenReturn(headers);
        return request;
    }
}
