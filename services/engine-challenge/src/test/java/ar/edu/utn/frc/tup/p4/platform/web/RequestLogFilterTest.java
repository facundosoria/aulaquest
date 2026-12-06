package ar.edu.utn.frc.tup.p4.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** Checks request correlation context for the access logging filter. */
class RequestLogFilterTest {

    private final RequestLogFilter filter = new RequestLogFilter();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void exposesValidCorrelationHeadersOnlyDuringTheRequest() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/ping");
        request.addHeader(IdentityHeaders.REQUEST_ID, "gateway-request_42");
        request.addHeader("traceparent", "00-0123456789abcdef0123456789abcdef-0123456789abcdef-01");
        AtomicReference<Map<String, String>> duringRequest = new AtomicReference<>();

        filter.doFilter(request, new MockHttpServletResponse(),
                (ignoredRequest, ignoredResponse) -> duringRequest.set(MDC.getCopyOfContextMap()));

        assertThat(duringRequest.get()).containsEntry("requestId", "gateway-request_42")
                .containsEntry("traceId", "0123456789abcdef0123456789abcdef")
                .containsEntry("spanId", "0123456789abcdef");
        assertThat(MDC.get("requestId")).isNull();
        assertThat(MDC.get("traceId")).isNull();
        assertThat(MDC.get("spanId")).isNull();
    }

    @Test
    void ignoresInvalidCorrelationValues() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/ping");
        request.addHeader(IdentityHeaders.REQUEST_ID, "invalid request id");
        request.addHeader("traceparent", "00-not-a-trace-id-not-a-span-id-01");
        AtomicReference<Map<String, String>> duringRequest = new AtomicReference<>();

        filter.doFilter(request, new MockHttpServletResponse(),
                (ignoredRequest, ignoredResponse) -> duringRequest.set(MDC.getCopyOfContextMap()));

        assertThat(duringRequest.get()).isNullOrEmpty();
    }

    @Test
    void clearsCorrelationContextWhenTheRequestFails() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/ping");
        request.addHeader(IdentityHeaders.REQUEST_ID, "failure-42");
        request.addHeader("traceparent", "00-0123456789abcdef0123456789abcdef-0123456789abcdef-01");

        assertThatThrownBy(() -> filter.doFilter(request, new MockHttpServletResponse(),
                (ignoredRequest, ignoredResponse) -> {
                    assertThat(MDC.get("requestId")).isEqualTo("failure-42");
                    throw new IllegalStateException("request failed");
                })).isInstanceOf(IllegalStateException.class);

        assertThat(MDC.get("requestId")).isNull();
        assertThat(MDC.get("traceId")).isNull();
        assertThat(MDC.get("spanId")).isNull();
    }
}
