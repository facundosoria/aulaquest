package com.utn.tpi.roadmap.clients.inventory;

import com.utn.tpi.roadmap.clients.ClientHttpTimeouts;
import com.utn.tpi.roadmap.clients.CorrelationPropagationInterceptor;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.support.StubClientsConfiguration;
import com.utn.tpi.roadmap.support.OutboundResilienceSupport;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URI;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * T-09.5: Inventario siempre publica el adaptador HTTP, sin modo stub
 * ni dobles, sin cambiar a los consumidores del puerto.
 */
class InventoryConfigTest {

    /** Runner con la configuración del cliente de Inventario. */
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(OutboundResilienceSupport.class, Config.class, InventoryConfig.class, StubClientsConfiguration.class)
            .withPropertyValues(
                    "app.clients.inventory.base-url=http://gateway",
                    "app.clients.inventory.lives-availability-path="
                            + "/api/accounting/courses/{courseId}/accounts/{studentId}/lives-availability",
                    "app.clients.inventory.cache-ttl=30s",
                    "app.clients.inventory.max-cache-size=500",
                    "app.clients.inventory.equip-summary-path="
                            + "/api/accounting/courses/{courseId}/accounts/{studentId}/equip-summary",
                    "app.clients.inventory.timeout=2s",
                    "app.clients.inventory.last-known-retention=24h");

    /** Infraestructura mínima del adaptador HTTP para el test de wiring. */
    @EnableConfigurationProperties(InventoryProperties.class)
    @Configuration
    static class Config {

        /** @return builder HTTP de prueba */
        @Bean
        RestClient.Builder restClientBuilder() {
            return RestClient.builder();
        }

        /** @return proveedor simulado sin credenciales reales */
        @Bean
        TechnicalTokenProvider technicalTokenProvider() {
            return target -> "test-token";
        }
    }

    @Test
    void alwaysPublishesTheRealClient() {
        runner.withPropertyValues(
                        "app.clients.inventory.token-audience=accounting-test-audience",
                        "app.clients.inventory.token-scope=accounting-test-scope")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(InventoryClient.class)).isInstanceOf(HttpInventoryClient.class);
                });
    }

    @Test
    void modeHttpWithoutConfirmedTargetFailsToStart() {
        runner.run(context -> assertThat(context).hasFailed());
    }

    @Test
    void wiresTheConfiguredTimeoutIntoTheRestClient() {
        runner.withPropertyValues(
                        "app.clients.inventory.token-audience=accounting-test-audience",
                        "app.clients.inventory.token-scope=accounting-test-scope")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    HttpInventoryClient client = (HttpInventoryClient) context.getBean(InventoryClient.class);
                    RestClient restClient = (RestClient) ReflectionTestUtils.getField(client, "restClient");
                    Object factory = ReflectionTestUtils.getField(restClient, "clientRequestFactory");

                    assertThat(factory).isInstanceOf(JdkClientHttpRequestFactory.class);
                    assertThat(ReflectionTestUtils.getField(factory, "readTimeout")).isEqualTo(Duration.ofMillis(2000));
                });
    }


    @Test
    void aNonPositiveTimeoutFailsToStart() {
        runner.withPropertyValues(
                        "app.clients.inventory.token-audience=accounting-test-audience",
                        "app.clients.inventory.token-scope=accounting-test-scope",
                        "app.clients.inventory.timeout=0s")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void propagatesTheIncomingTraceIdToAccounting() throws Exception {
        MockHttpServletRequest incoming = new MockHttpServletRequest();
        incoming.addHeader("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        incoming.addHeader("X-Request-Id", "req-123");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(incoming));
        try {
            HttpRequest outgoing = executeInterceptor();

            assertThat(outgoing.getHeaders().getFirst("traceparent"))
                    .isEqualTo("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
            assertThat(outgoing.getHeaders().getFirst("X-Request-Id")).isEqualTo("req-123");
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    void withoutAnIncomingRequestItDoesNotAddCorrelationHeaders() throws Exception {
        RequestContextHolder.resetRequestAttributes();

        HttpRequest outgoing = executeInterceptor();

        assertThat(outgoing.getHeaders().containsHeader("traceparent")).isFalse();
        assertThat(outgoing.getHeaders().containsHeader("X-Request-Id")).isFalse();
    }

    /**
     * Corre el interceptor de correlación sobre una request saliente de prueba y devuelve la request vista por la ejecución.
     * @return request saliente con los headers que agregó el interceptor
     * @throws Exception si la ejecución simulada falla
     */
    private static HttpRequest executeInterceptor() throws Exception {
        MockClientHttpRequest outgoing =
                new MockClientHttpRequest(HttpMethod.GET, URI.create("http://gateway/api/accounting"));
        AtomicReference<HttpRequest> seen = new AtomicReference<>();
        ClientHttpRequestExecution execution = (request, body) -> {
            seen.set(request);
            return new MockClientHttpResponse(new byte[0], HttpStatus.OK);
        };

        CorrelationPropagationInterceptor.propagate().intercept(outgoing, new byte[0], execution);

        return seen.get();
    }

    /** Runner con los properties del classpath y perfiles incluidos. */
    private final ApplicationContextRunner configDataRunner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(OutboundResilienceSupport.class, Config.class, InventoryConfig.class);

    @Test
    void integratedProfileSelectsTheHttpClient() {
        configDataRunner
                .withPropertyValues("spring.profiles.active=integrated")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(InventoryClient.class)).isInstanceOf(HttpInventoryClient.class);
                    InventoryProperties properties = context.getBean(InventoryProperties.class);
                    assertThat(properties.tokenAudience()).isEqualTo("accounting-service");
                    assertThat(properties.tokenScope()).isEqualTo("accounting.account.read");
                });
    }
}
