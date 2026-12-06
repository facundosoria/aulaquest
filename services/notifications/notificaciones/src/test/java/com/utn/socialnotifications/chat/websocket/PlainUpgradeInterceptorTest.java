package com.utn.socialnotifications.chat.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class PlainUpgradeInterceptorTest {

    private PlainUpgradeInterceptor interceptor;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        interceptor = new PlainUpgradeInterceptor();
        request = new MockHttpServletRequest("GET", "/api/notifications/chat/ws");
        response = new MockHttpServletResponse();
    }

    @Test
    void letsAWebSocketUpgradePass() {
        request.addHeader("Upgrade", "WebSocket");

        assertTrue(handshake());
    }

    @Test
    void refusesAPlainRequestWith400() {
        assertFalse(handshake());
        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
    }

    @Test
    void refusesAnUpgradeToAnotherProtocol() {
        request.addHeader("Upgrade", "h2c");

        assertFalse(handshake());
        assertEquals(HttpStatus.BAD_REQUEST.value(), response.getStatus());
    }

    private boolean handshake() {
        return interceptor.beforeHandshake(new ServletServerHttpRequest(request),
                new ServletServerHttpResponse(response), null, new HashMap<>());
    }
}
