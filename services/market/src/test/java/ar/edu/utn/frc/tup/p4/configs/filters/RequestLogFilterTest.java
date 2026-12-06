package ar.edu.utn.frc.tup.p4.configs.filters;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for RequestLogFilter.
 */
@ExtendWith(MockitoExtension.class)
class RequestLogFilterTest {

    private RequestLogFilter filter;

    @Mock
    private FilterChain filterChain;

    @BeforeEach
    void setUp() {
        filter = new RequestLogFilter();
        MDC.clear();
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    @DisplayName("Debe cargar X-Request-Id válido en MDC durante la ejecución del filtro y limpiarlo después")
    void shouldPutAndRemoveValidRequestIdInMdc() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/market/courses/1/catalog");
        request.addHeader("X-Request-Id", "req-test-12345");
        MockHttpServletResponse response = new MockHttpServletResponse();

        doAnswer(invocation -> {
            assertEquals("req-test-12345", MDC.get(RequestLogFilter.MDC_REQUEST_ID_KEY));
            return null;
        }).when(filterChain).doFilter(request, response);

        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        assertNull(MDC.get(RequestLogFilter.MDC_REQUEST_ID_KEY));
    }

    @Test
    @DisplayName("Debe descartar X-Request-Id malformado y no agregarlo al MDC")
    void shouldIgnoreMalformedRequestId() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/market/courses/1/catalog");
        request.addHeader("X-Request-Id", "invalid id with spaces & dangerous chars!");
        MockHttpServletResponse response = new MockHttpServletResponse();

        doAnswer(invocation -> {
            assertNull(MDC.get(RequestLogFilter.MDC_REQUEST_ID_KEY));
            return null;
        }).when(filterChain).doFilter(request, response);

        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        assertNull(MDC.get(RequestLogFilter.MDC_REQUEST_ID_KEY));
    }

    @Test
    @DisplayName("Debe extraer traceId y spanId válidos del header traceparent durante la ejecución del filtro y limpiarlos después")
    void shouldPutAndRemoveTraceAndSpanIdInMdc() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/market/courses/1/catalog");
        request.addHeader("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        MockHttpServletResponse response = new MockHttpServletResponse();

        doAnswer(invocation -> {
            assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", MDC.get(RequestLogFilter.MDC_TRACE_ID_KEY));
            assertEquals("00f067aa0ba902b7", MDC.get(RequestLogFilter.MDC_SPAN_ID_KEY));
            return null;
        }).when(filterChain).doFilter(request, response);

        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        assertNull(MDC.get(RequestLogFilter.MDC_TRACE_ID_KEY));
        assertNull(MDC.get(RequestLogFilter.MDC_SPAN_ID_KEY));
    }

    @Test
    @DisplayName("Debe descartar un traceparent malformado y no agregar traceId ni spanId al MDC")
    void shouldIgnoreMalformedTraceparent() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/market/courses/1/catalog");
        request.addHeader("traceparent", "not-a-valid-traceparent");
        MockHttpServletResponse response = new MockHttpServletResponse();

        doAnswer(invocation -> {
            assertNull(MDC.get(RequestLogFilter.MDC_TRACE_ID_KEY));
            assertNull(MDC.get(RequestLogFilter.MDC_SPAN_ID_KEY));
            return null;
        }).when(filterChain).doFilter(request, response);

        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        assertNull(MDC.get(RequestLogFilter.MDC_TRACE_ID_KEY));
        assertNull(MDC.get(RequestLogFilter.MDC_SPAN_ID_KEY));
    }
}
