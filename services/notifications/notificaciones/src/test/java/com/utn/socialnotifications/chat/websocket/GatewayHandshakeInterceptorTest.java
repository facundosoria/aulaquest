package com.utn.socialnotifications.chat.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.chat.security.IdentityHeaders;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class GatewayHandshakeInterceptorTest {

    private GatewayHandshakeInterceptor interceptor;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private Map<String, Object> attributes;

    @BeforeEach
    void setUp() {
        interceptor = new GatewayHandshakeInterceptor();
        request = new MockHttpServletRequest("GET", "/api/notifications/chat/ws");
        response = new MockHttpServletResponse();
        attributes = new HashMap<>();
    }

    @Test
    void acceptsAnUpgradeTheGatewayVouchedFor() {
        String userId = UUID.randomUUID().toString();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.USER_PRINCIPAL_TYPE);
        request.addHeader(IdentityHeaders.USER_ID, userId);

        assertTrue(interceptor.beforeHandshake(httpRequest(), httpResponse(), null, attributes));
        assertEquals(userId, attributes.get(GatewayHandshakeInterceptor.USER_ID_ATTRIBUTE));
    }

    @Test
    void rejectsAnUpgradeWithoutIdentityWith401() throws Exception {
        assertFalse(interceptor.beforeHandshake(httpRequest(), httpResponse(), null, attributes));
        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
        assertTrue(attributes.isEmpty());
        assertEquals("application/problem+json", response.getContentType());
        assertTrue(response.getContentAsString().contains("\"code\":\"UNAUTHENTICATED\""));
        assertTrue(response.getContentAsString().contains("https://tpi.utn.frc/errors/not-authenticated"));
    }

    @Test
    void rejectsAServiceToServiceUpgrade() {
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(IdentityHeaders.USER_ID, UUID.randomUUID().toString());

        assertFalse(interceptor.beforeHandshake(httpRequest(), httpResponse(), null, attributes));
        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
    }

    @Test
    void rejectsAUserIdThatIsNotAnIdentifier() {
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.USER_PRINCIPAL_TYPE);
        request.addHeader(IdentityHeaders.USER_ID, "not-a-uuid");

        assertFalse(interceptor.beforeHandshake(httpRequest(), httpResponse(), null, attributes));
        assertEquals(HttpStatus.UNAUTHORIZED.value(), response.getStatus());
    }

    private ServerHttpRequest httpRequest() {
        return new ServletServerHttpRequest(request);
    }

    private ServerHttpResponse httpResponse() {
        return new ServletServerHttpResponse(response);
    }
}
