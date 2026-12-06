package com.utn.tpi.roadmap.clients;

import com.utn.tpi.roadmap.common.web.CorrelationContext;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URI;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Propaga {@code traceparent} y {@code X-Request-Id} de la request entrante a
 * cada llamada saliente mediante el customizer compartido de clientes.
 */
class CorrelationPropagationInterceptorTest {

    /** Traceparent W3C de prueba. */
    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    /** Request id de correlación de prueba. */
    private static final String REQUEST_ID = "req-123";

    /**
     * Los clientes salientes no registran el interceptor por su cuenta: dependen
     * de que el customizer llegue al builder autoconfigurado y sobreviva al clone.
     */
    @Test
    void theAutoconfiguredBuilderPropagatesCorrelationOnceCloned() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
                .withUserConfiguration(CorrelationPropagationConfig.class)
                .run(context -> {
                    RestClient.Builder builder = context.getBean(RestClient.Builder.class).clone();
                    MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
                    server.expect(requestTo("http://downstream/api/roadmap"))
                            .andExpect(header("traceparent", TRACEPARENT))
                            .andRespond(withSuccess());

                    try (CorrelationContext.Scope ignored = CorrelationContext.open(TRACEPARENT, REQUEST_ID)) {
                        builder.build().get().uri("http://downstream/api/roadmap").retrieve().toBodilessEntity();
                    }

                    server.verify();
                });
    }

    @Test
    void propagatesCorrelationHeadersToTheDownstreamRequest() {
        RestClient.Builder builder = RestClient.builder();
        new CorrelationPropagationConfig().correlationPropagationCustomizer().customize(builder);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://downstream/api/roadmap"))
                .andExpect(header("traceparent", TRACEPARENT))
                .andExpect(header("X-Request-Id", REQUEST_ID))
                .andRespond(withSuccess());

        MockHttpServletRequest incoming = new MockHttpServletRequest();
        incoming.addHeader("traceparent", TRACEPARENT);
        incoming.addHeader("X-Request-Id", REQUEST_ID);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(incoming));
        try {
            builder.build().get().uri("http://downstream/api/roadmap").retrieve().toBodilessEntity();
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }

        server.verify();
    }

    @Test
    void doesNotOverrideHeadersAlreadySetByTheClient() throws Exception {
        MockHttpServletRequest incoming = new MockHttpServletRequest();
        incoming.addHeader("X-Request-Id", "incoming-id");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(incoming));
        try {
            MockClientHttpRequest outgoing =
                    new MockClientHttpRequest(HttpMethod.GET, URI.create("http://downstream/api/roadmap"));
            outgoing.getHeaders().set("X-Request-Id", "explicit-id");
            AtomicReference<MockClientHttpRequest> seen = new AtomicReference<>();
            ClientHttpRequestExecution execution = (request, body) -> {
                seen.set((MockClientHttpRequest) request);
                return new MockClientHttpResponse(new byte[0], HttpStatus.OK);
            };

            CorrelationPropagationInterceptor.propagate().intercept(outgoing, new byte[0], execution);

            assertThat(seen.get().getHeaders().getFirst("X-Request-Id")).isEqualTo("explicit-id");
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    void withoutAnIncomingRequestItDoesNotAddCorrelationHeaders() throws Exception {
        RequestContextHolder.resetRequestAttributes();
        MockClientHttpRequest outgoing =
                new MockClientHttpRequest(HttpMethod.GET, URI.create("http://downstream/api/roadmap"));
        AtomicReference<MockClientHttpRequest> seen = new AtomicReference<>();
        ClientHttpRequestExecution execution = (request, body) -> {
            seen.set((MockClientHttpRequest) request);
            return new MockClientHttpResponse(new byte[0], HttpStatus.OK);
        };

        CorrelationPropagationInterceptor.propagate().intercept(outgoing, new byte[0], execution);

        assertThat(seen.get().getHeaders().containsHeader("traceparent")).isFalse();
        assertThat(seen.get().getHeaders().containsHeader("X-Request-Id")).isFalse();
    }
}
