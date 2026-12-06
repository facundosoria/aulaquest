package com.utn.socialnotifications.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.stream.Stream;

import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.boot.restclient.RestTemplateCustomizer;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

class HttpClientConfigTest {

    private HttpClientConfig config;
    private PoolingHttpClientConnectionManager connectionManager;
    private CloseableHttpClient httpClient;

    @BeforeEach
    void setUp() {
        config = new HttpClientConfig(150, 30, 2500, 4000, 1500, 120, 45);
        connectionManager = config.poolingHttpClientConnectionManager();
        httpClient = config.pooledCloseableHttpClient(connectionManager);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (httpClient != null) {
            httpClient.close();
        }
        if (connectionManager != null) {
            connectionManager.close();
        }
    }

    @Test
    void configuresConnectionManagerLimits() {
        assertThat(connectionManager.getMaxTotal()).isEqualTo(150);
        assertThat(connectionManager.getDefaultMaxPerRoute()).isEqualTo(30);
    }

    @Test
    void configuresDefaultConnectionManagerLimits() throws Exception {
        final HttpClientConfig defaultConfig = new HttpClientConfig(200, 50, 2000, 5000, 1000, 60, 30);
        try (PoolingHttpClientConnectionManager cm = defaultConfig.poolingHttpClientConnectionManager()) {
            assertThat(cm.getMaxTotal()).isEqualTo(200);
            assertThat(cm.getDefaultMaxPerRoute()).isEqualTo(50);
        }
    }

    @Test
    void producesHttpComponentsClientHttpRequestFactory() {
        final ClientHttpRequestFactory factory = config.clientHttpRequestFactory(httpClient);
        assertThat(factory).isInstanceOf(HttpComponentsClientHttpRequestFactory.class);
    }

    @Test
    void customizerAppliesHttpComponentsFactoryToRestTemplate() {
        final RestTemplateCustomizer customizer = config.pooledRestTemplateCustomizer(httpClient);
        final RestTemplate restTemplate = new RestTemplate();
        customizer.customize(restTemplate);

        assertThat(restTemplate.getRequestFactory()).isInstanceOf(HttpComponentsClientHttpRequestFactory.class);
    }

    @Test
    void restTemplateBuilderCreatesTemplateWithPooledFactory() {
        final RestTemplateCustomizer customizer = config.pooledRestTemplateCustomizer(httpClient);
        final RestTemplateBuilder builder = config.restTemplateBuilder(providerOf(customizer));

        final RestTemplate restTemplate = builder.build();
        assertThat(restTemplate.getRequestFactory()).isInstanceOf(HttpComponentsClientHttpRequestFactory.class);
    }

    @Test
    void restTemplateBuilderPropagatesDistributedTracingAndBusinessHeaders() {
        final RestTemplateCustomizer customizer = config.pooledRestTemplateCustomizer(httpClient);
        final String traceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        final String authHeader = "Bearer mock-token";
        final String scopeHeader = "accounting.read";

        final ClientHttpRequestInterceptor tracingInterceptor = (request, body, execution) -> {
            request.getHeaders().add("traceparent", traceparent);
            return execution.execute(request, body);
        };

        final RestTemplateBuilder builder = config.restTemplateBuilder(providerOf(customizer))
                .additionalInterceptors(tracingInterceptor);
        final RestTemplate restTemplate = builder.build();

        final MockRestServiceServer mockServer = MockRestServiceServer.bindTo(restTemplate).build();
        mockServer.expect(requestTo("http://upstream-service/api/resource"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("traceparent", traceparent))
                .andExpect(header("Authorization", authHeader))
                .andExpect(header("X-Service-Scopes", scopeHeader))
                .andRespond(withSuccess("{\"status\":\"ok\"}", MediaType.APPLICATION_JSON));

        final HttpHeaders headers = new HttpHeaders();
        headers.set("Authorization", authHeader);
        headers.set("X-Service-Scopes", scopeHeader);
        final ResponseEntity<String> response = restTemplate.exchange(
                "http://upstream-service/api/resource",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("ok");
        mockServer.verify();
    }

    @SuppressWarnings("unchecked")
    private ObjectProvider<RestTemplateCustomizer> providerOf(final RestTemplateCustomizer customizer) {
        final ObjectProvider<RestTemplateCustomizer> provider =
                (ObjectProvider<RestTemplateCustomizer>) Mockito.mock(ObjectProvider.class);
        Mockito.when(provider.orderedStream()).thenReturn(Stream.of(customizer));
        return provider;
    }
}
