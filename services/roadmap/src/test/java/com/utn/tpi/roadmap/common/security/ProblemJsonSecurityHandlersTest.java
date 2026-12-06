package com.utn.tpi.roadmap.common.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pruebas del cuerpo problem+json del 401 y el 403 del filtro de seguridad (#214).
 */
class ProblemJsonSecurityHandlersTest {

    private static final String TRACEPARENT =
            "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final ProblemJsonSecurityHandlers handlers = new ProblemJsonSecurityHandlers(objectMapper);

    @Test
    void commenceWritesUnauthenticatedProblemJson() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        handlers.commence(new MockHttpServletRequest(), response, new InsufficientAuthenticationException("no"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).isEqualTo("application/problem+json");
        JsonNode body = objectMapper.readTree(response.getContentAsString());
        assertThat(body.get("code").asText()).isEqualTo("UNAUTHENTICATED");
        assertThat(body.get("params").isObject()).isTrue();
        assertThat(body.get("errors").isArray()).isTrue();
        assertThat(body.get("timestamp").isTextual()).isTrue();
        assertThat(body.has("trace_id")).isFalse();
    }

    @Test
    void handleWritesForbiddenProblemJson() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        handlers.handle(new MockHttpServletRequest(), response, new AccessDeniedException("no"));

        assertThat(response.getStatus()).isEqualTo(403);
        JsonNode body = objectMapper.readTree(response.getContentAsString());
        assertThat(body.get("code").asText()).isEqualTo("FORBIDDEN");
    }

    @Test
    void keepsTraceIdFromTraceparent() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("traceparent", TRACEPARENT);
        MockHttpServletResponse response = new MockHttpServletResponse();

        handlers.commence(request, response, new InsufficientAuthenticationException("no"));

        JsonNode body = objectMapper.readTree(response.getContentAsString());
        assertThat(body.get("trace_id").asText()).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
    }
}
