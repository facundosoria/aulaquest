package ar.edu.utn.frc.tup.p4.community.shared.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.community.shared.security.IdentityHeaders;
import jakarta.servlet.FilterChain;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestLogFilterTest {

    private static final String TRACE_ID = "0af7651916cd43dd8448eb211c80319c";
    private static final String SPAN_ID = "b7ad6b7169203331";

    private final RequestLogFilter filter = new RequestLogFilter();

    @Test
    void putsIdsInMdcDuringTheRequestAndClearsThemAfterwards() throws Exception {
        final MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/community/whoami");
        req.addHeader(IdentityHeaders.REQUEST_ID, "req-1:a");
        req.addHeader("traceparent", "00-" + TRACE_ID + "-" + SPAN_ID + "-01");
        final Map<String, String> seen = new HashMap<>();
        final FilterChain chain = (request, response) -> {
            seen.put("requestId", MDC.get("requestId"));
            seen.put("traceId", MDC.get("traceId"));
            seen.put("spanId", MDC.get("spanId"));
        };

        filter.doFilter(req, new MockHttpServletResponse(), chain);

        assertThat(seen).containsEntry("requestId", "req-1:a")
                .containsEntry("traceId", TRACE_ID)
                .containsEntry("spanId", SPAN_ID);
        assertThat(MDC.get("requestId")).isNull();
        assertThat(MDC.get("traceId")).isNull();
        assertThat(MDC.get("spanId")).isNull();
    }

    @Test
    void ignoresInvalidIdsAndStillClearsTheMdcWhenTheChainFails() {
        final MockHttpServletRequest req = new MockHttpServletRequest("GET", "/x");
        req.addHeader(IdentityHeaders.REQUEST_ID, "bad id with spaces");
        req.addHeader("traceparent", "not-a-traceparent");
        final Map<String, String> seen = new HashMap<>();
        final FilterChain chain = (request, response) -> {
            seen.put("requestId", MDC.get("requestId"));
            seen.put("traceId", MDC.get("traceId"));
            throw new IllegalStateException("boom");
        };

        assertThatThrownBy(() -> filter.doFilter(req, new MockHttpServletResponse(), chain))
                .isInstanceOf(IllegalStateException.class);

        assertThat(seen.get("requestId")).isNull();
        assertThat(seen.get("traceId")).isNull();
        assertThat(MDC.get("requestId")).isNull();
    }

    @Test
    void worksWithoutAnyCorrelationHeader() throws Exception {
        final MockHttpServletRequest req = new MockHttpServletRequest("GET", "/x");
        final Map<String, String> seen = new HashMap<>();

        filter.doFilter(req, new MockHttpServletResponse(),
                (request, response) -> seen.put("requestId", MDC.get("requestId")));

        assertThat(seen.get("requestId")).isNull();
    }
}
