package ar.edu.utn.frc.tup.p4.web;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class RequestIdMdcFilterTest {

    private final RequestIdMdcFilter filter = new RequestIdMdcFilter();

    @Test
    void publishesTheHeaderInTheMdcForTheWholeRequest() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal");
        request.addHeader(IdentityHeaders.REQUEST_ID, "req-1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean executed = new AtomicBoolean(false);
        FilterChain chain = (req, res) -> {
            assertThat(MDC.get(RequestIdMdcFilter.MDC_KEY)).isEqualTo("req-1");
            executed.set(true);
        };

        filter.doFilter(request, response, chain);

        assertThat(executed).isTrue();
        assertThat(MDC.get(RequestIdMdcFilter.MDC_KEY)).isNull();
    }

    @Test
    void withoutTheHeaderLeavesTheMdcUntouchedAndDoesNotFail() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean executed = new AtomicBoolean(false);
        FilterChain chain = (req, res) -> {
            assertThat(MDC.get(RequestIdMdcFilter.MDC_KEY)).isNull();
            executed.set(true);
        };

        filter.doFilter(request, response, chain);

        assertThat(executed).isTrue();
        assertThat(MDC.get(RequestIdMdcFilter.MDC_KEY)).isNull();
    }

    @Test
    void discardsAMalformedHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal");
        request.addHeader(IdentityHeaders.REQUEST_ID, "req with spaces");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> assertThat(MDC.get(RequestIdMdcFilter.MDC_KEY)).isNull();

        filter.doFilter(request, response, chain);

        assertThat(MDC.get(RequestIdMdcFilter.MDC_KEY)).isNull();
    }

    @Test
    void removesTheRequestIdEvenWhenTheChainFails() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal");
        request.addHeader(IdentityHeaders.REQUEST_ID, "req-1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> {
            throw new IllegalStateException("later filter failed");
        };

        try {
            filter.doFilter(request, response, chain);
        } catch (Exception expected) {
            assertThat(expected).isInstanceOf(IllegalStateException.class);
        }

        assertThat(MDC.get(RequestIdMdcFilter.MDC_KEY)).isNull();
    }
}
