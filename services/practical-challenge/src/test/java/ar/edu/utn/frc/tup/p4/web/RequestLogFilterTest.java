package ar.edu.utn.frc.tup.p4.web;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class RequestLogFilterTest {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    private final RequestLogFilter filter = new RequestLogFilter();

    @Test
    void propagatesTraceIdToMdc() throws Exception {
        MockHttpServletRequest request =
                new MockHttpServletRequest("GET", "/api/practical-challenge/public/ping");
        request.addHeader("traceparent", "00-" + TRACE_ID + "-00f067aa0ba902b7-01");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean executed = new AtomicBoolean(false);
        FilterChain chain = (req, res) -> {
            assertThat(MDC.get("traceId")).isEqualTo(TRACE_ID);
            executed.set(true);
        };

        filter.doFilter(request, response, chain);

        assertThat(executed).isTrue();
        assertThat(MDC.get("traceId")).isNull();
    }

    @Test
    void discardsAnInvalidTraceparent() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal");
        request.addHeader("traceparent", "00-not-hex-01");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> assertThat(MDC.get("traceId")).isNull();

        filter.doFilter(request, response, chain);
    }

    @Test
    void withoutHeadersPublishesNothingInMdc() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> assertThat(MDC.get("traceId")).isNull();

        filter.doFilter(request, response, chain);
    }

    @Test
    void removesTheTraceIdEvenWhenTheChainFails() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal");
        request.addHeader("traceparent", "00-" + TRACE_ID + "-00f067aa0ba902b7-01");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> {
            throw new IllegalStateException("later filter failed");
        };

        try {
            filter.doFilter(request, response, chain);
        } catch (Exception expected) {
            assertThat(expected).isInstanceOf(IllegalStateException.class);
        }

        assertThat(MDC.get("traceId")).isNull();
    }

    @Test
    void logsThePathButNeverTheQueryStringWhereAPairingCodeTravels(CapturedOutput output) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET",
                "/api/practical-challenge/public/assessment/launch/run.ps1");
        request.setQueryString("code=7KQX-M2XP");
        request.addParameter("code", "7KQX-M2XP");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> { });

        assertThat(output.getAll()).contains("GET /api/practical-challenge/public/assessment/launch/run.ps1 -> 200")
                .doesNotContain("7KQX").doesNotContain("code=");
    }
}
