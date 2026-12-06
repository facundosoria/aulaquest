package com.utn.tpi.roadmap.clients.backoffice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.support.OutboundResilienceSupport;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** Wiring del cliente PAR con timeout explícito. */
class ParCatalogConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(OutboundResilienceSupport.class, Config.class, ParCatalogConfig.class)
            .withPropertyValues(
                    "app.clients.backoffice.base-url=http://gateway",
                    "app.clients.backoffice.parameters-path=/api/backoffice/parameters",
                    "app.clients.backoffice.cache-ttl=30s",
                    "app.clients.backoffice.max-cache-size=50");

    @EnableConfigurationProperties(ParCatalogProperties.class)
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

        /** @return mapper para el JSON crudo de Backoffice */
        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }
    }

    @Test
    void publishesTheClientWithTheConfiguredTimeout() {
        runner.withPropertyValues("app.clients.backoffice.timeout=3s").run(context -> {
            assertThat(context).hasNotFailed();
            ParCatalogClient client = context.getBean(ParCatalogClient.class);
            RestClient restClient = (RestClient) ReflectionTestUtils.getField(client, "restClient");
            Object factory = ReflectionTestUtils.getField(restClient, "clientRequestFactory");

            assertThat(factory).isInstanceOf(JdkClientHttpRequestFactory.class);
            assertThat(ReflectionTestUtils.getField(factory, "readTimeout")).isEqualTo(Duration.ofMillis(3000));
        });
    }

    @Test
    void aNonPositiveTimeoutFailsToStart() {
        runner.withPropertyValues("app.clients.backoffice.timeout=0s")
                .run(context -> assertThat(context).hasFailed());
    }
}
