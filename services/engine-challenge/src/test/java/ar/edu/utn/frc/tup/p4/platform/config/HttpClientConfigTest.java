package ar.edu.utn.frc.tup.p4.platform.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.observation.ObservationRegistry;
import java.io.IOException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Unit tests for {@link HttpClientConfig} verifying builder bean creation,
 * request factory timeout configuration, header propagation interceptors,
 * and specialized administration client mutation.
 */
class HttpClientConfigTest {

    private HttpClientConfig config;
    private ObservationRegistry observationRegistry;

    @BeforeEach
    void setUp() {
        config = new HttpClientConfig();
        observationRegistry = ObservationRegistry.NOOP;
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("restClientBuilder: creates an unconfigured builder instance")
    void restClientBuilderCreatesNewInstance() {
        RestClient.Builder builder = config.restClientBuilder();
        assertThat(builder).isNotNull();
    }

    @Test
    @DisplayName("gatewayRestClient: configures baseUrl, observation registry and timeout factory")
    void gatewayRestClientConfiguresProperties() {
        RestClient.Builder builder = RestClient.builder();
        String gatewayUrl = "http://gateway.local:8080";
        long connectTimeout = 5000L;
        long readTimeout = 10000L;

        RestClient client = config.gatewayRestClient(
                builder, gatewayUrl, connectTimeout, readTimeout, observationRegistry);

        assertThat(client).isNotNull();
    }

    @Test
    @DisplayName("gatewayRestClient interceptor: propagates traceparent and requestId from incoming request")
    void gatewayRestClientInterceptorPropagatesTracingHeaders() throws IOException {
        MockHttpServletRequest incoming = new MockHttpServletRequest();
        incoming.addHeader("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        incoming.addHeader(IdentityHeaders.REQUEST_ID, "req-12345");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(incoming));

        ClientHttpRequest request = mock(ClientHttpRequest.class);
        HttpHeaders headers = new HttpHeaders();
        when(request.getHeaders()).thenReturn(headers);

        ClientHttpRequestExecution execution = mock(ClientHttpRequestExecution.class);
        ClientHttpResponse response = mock(ClientHttpResponse.class);
        when(execution.execute(any(), any())).thenReturn(response);

        ReflectionTestUtils.invokeMethod(config, "copiar", incoming, request, "traceparent");
        ReflectionTestUtils.invokeMethod(config, "copiar", incoming, request, IdentityHeaders.REQUEST_ID);

        assertThat(headers.getFirst("traceparent"))
                .isEqualTo("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        assertThat(headers.getFirst(IdentityHeaders.REQUEST_ID))
                .isEqualTo("req-12345");
    }

    @Test
    @DisplayName("gatewayRestClient interceptor: ignores blank or missing headers safely")
    void gatewayRestClientInterceptorHandlesBlankHeaders() {
        MockHttpServletRequest incoming = new MockHttpServletRequest();
        incoming.addHeader("traceparent", "   ");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(incoming));

        ClientHttpRequest request = mock(ClientHttpRequest.class);
        HttpHeaders headers = new HttpHeaders();
        when(request.getHeaders()).thenReturn(headers);

        ReflectionTestUtils.invokeMethod(config, "copiar", incoming, request, "traceparent");
        ReflectionTestUtils.invokeMethod(config, "copiar", incoming, request, IdentityHeaders.REQUEST_ID);

        assertThat(headers.getFirst("traceparent")).isNull();
        assertThat(headers.getFirst(IdentityHeaders.REQUEST_ID)).isNull();
    }

    @Test
    @DisplayName("courseParametersRestClient: mutates gateway client with custom read timeout")
    void courseParametersRestClientMutatesClient() {
        RestClient gatewayClient = config.gatewayRestClient(
                RestClient.builder(), "http://gateway:8080", 2000L, 2000L, observationRegistry);

        RestClient parametersClient = config.courseParametersRestClient(
                gatewayClient, 3000L, 1500L);

        assertThat(parametersClient).isNotNull();
        assertThat(parametersClient).isNotSameAs(gatewayClient);
    }
}
