package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.assertj.core.api.Assertions.assertThat;

class KafkaCorrelationContextTest {

    private final KafkaCorrelationContext context = new KafkaCorrelationContext();

    @AfterEach
    void clearsRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void preservesValidIncomingCorrelation() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("traceparent",
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        request.addHeader(IdentityHeaders.REQUEST_ID, "request-42");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        KafkaCorrelationContext.Correlation correlation = context.current();

        assertThat(correlation.traceparent()).isEqualTo(
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        assertThat(correlation.requestId()).isEqualTo("request-42");
    }

    @Test
    void createsContractValidCorrelationOutsideAnHttpRequest() {
        KafkaCorrelationContext.Correlation correlation = context.current();

        assertThat(correlation.traceparent())
                .matches("00-(?!0{32})[0-9a-f]{32}-(?!0{16})[0-9a-f]{16}-01");
        assertThat(correlation.requestId())
                .matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }

    @Test
    void replacesAllZeroTraceparentAndBlankRequestIdWithValidGeneratedValues() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("traceparent",
                "00-00000000000000000000000000000000-00f067aa0ba902b7-01");
        request.addHeader(IdentityHeaders.REQUEST_ID, "   ");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        KafkaCorrelationContext.Correlation correlation = context.current();

        assertThat(correlation.traceparent())
                .matches("00-(?!0{32})[0-9a-f]{32}-(?!0{16})[0-9a-f]{16}-01");
        assertThat(correlation.requestId())
                .matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }
}
