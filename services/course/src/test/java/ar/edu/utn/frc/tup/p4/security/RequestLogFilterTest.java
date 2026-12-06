package ar.edu.utn.frc.tup.p4.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequestLogFilterTest {

    private RequestLogFilter filter;

    @BeforeEach
    void setUp() {
        filter = new RequestLogFilter();
    }

    @Test
    void setsAndCleansMdcWithValidCorrelationHeaders() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/test");
        request.addHeader(IdentityHeaders.REQUEST_ID, "req-12345");
        request.addHeader("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicBoolean chainExecuted = new AtomicBoolean(false);
        FilterChain filterChain = (req, res) -> {
            chainExecuted.set(true);
            assertThat(MDC.get("requestId")).isEqualTo("req-12345");
            assertThat(MDC.get("traceId")).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
            assertThat(MDC.get("spanId")).isEqualTo("00f067aa0ba902b7");
        };

        filter.doFilterInternal(request, response, filterChain);

        assertTrue(chainExecuted.get());
        assertNull(MDC.get("requestId"));
        assertNull(MDC.get("traceId"));
        assertNull(MDC.get("spanId"));
    }

    @Test
    void handlesNullAndMalformedHeadersGracefully() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/test");
        // No headers at all
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicBoolean chainExecuted = new AtomicBoolean(false);
        FilterChain filterChain = (req, res) -> {
            chainExecuted.set(true);
            assertNull(MDC.get("requestId"));
            assertNull(MDC.get("traceId"));
            assertNull(MDC.get("spanId"));
        };

        filter.doFilterInternal(request, response, filterChain);
        assertTrue(chainExecuted.get());

        // Malformed traceparent: too short, non-hex, invalid length
        request = new MockHttpServletRequest("POST", "/api/test");
        request.addHeader("traceparent", "00-short-invalid-01");
        request.addHeader(IdentityHeaders.REQUEST_ID, "invalid id with spaces!");

        filter.doFilterInternal(request, response, (req, res) -> {
            assertNull(MDC.get("requestId"));
            assertNull(MDC.get("traceId"));
            assertNull(MDC.get("spanId"));
        });
    }
}
