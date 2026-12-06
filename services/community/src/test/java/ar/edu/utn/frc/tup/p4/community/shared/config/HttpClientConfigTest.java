package ar.edu.utn.frc.tup.p4.community.shared.config;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class HttpClientConfigTest {

    private static final String GATEWAY = "http://gateway.test";
    private static final String TRACEPARENT = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

    private static final Duration CONNECT = Duration.ofSeconds(2);
    private static final Duration READ = Duration.ofSeconds(3);

    private final HttpClientConfig config = new HttpClientConfig();

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void copiesTraceHeadersFromTheIncomingRequest() {
        final MockHttpServletRequest incoming = new MockHttpServletRequest();
        incoming.addHeader("traceparent", TRACEPARENT);
        incoming.addHeader("X-Request-Id", "req-9");
        incoming.addHeader("X-Tpi-Variant", "blue");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(incoming));
        final RestClient.Builder builder = config.restClientBuilder(CONNECT, READ);
        final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        final RestClient client = config.gatewayRestClient(builder, GATEWAY);
        server.expect(requestTo(GATEWAY + "/ping"))
                .andExpect(header("traceparent", TRACEPARENT))
                .andExpect(header("X-Request-Id", "req-9"))
                .andExpect(header("X-Tpi-Variant", "blue"))
                .andRespond(withSuccess());

        client.get().uri("/ping").retrieve().toBodilessEntity();

        server.verify();
    }

    @Test
    void sendsNoTraceHeadersOutsideARequest() {
        final RestClient.Builder builder = config.restClientBuilder(CONNECT, READ);
        final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        final RestClient client = config.gatewayRestClient(builder, GATEWAY);
        server.expect(requestTo(GATEWAY + "/ping"))
                .andExpect(headerDoesNotExist("traceparent"))
                .andRespond(withSuccess());

        client.get().uri("/ping").retrieve().toBodilessEntity();

        server.verify();
    }

    @Test
    void skipsBlankIncomingHeaders() {
        final MockHttpServletRequest incoming = new MockHttpServletRequest();
        incoming.addHeader("X-Request-Id", " ");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(incoming));
        final RestClient.Builder builder = config.restClientBuilder(CONNECT, READ);
        final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        final RestClient client = config.gatewayRestClient(builder, GATEWAY);
        server.expect(requestTo(GATEWAY + "/ping"))
                .andExpect(headerDoesNotExist("X-Request-Id"))
                .andRespond(withSuccess());

        client.get().uri("/ping").retrieve().toBodilessEntity();

        server.verify();
    }
}
