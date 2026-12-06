package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.support.StubClientsConfiguration;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * T-03.5: {@code app.clients.courses.mode} elige el bean publicado. Los
 * consumidores dependen solo de {@link CohortOwnershipClient}: no notan
 * la diferencia entre el cliente real y el doble.
 */
class CoursesCatalogConfigTest {

    /** Runner con las properties obligatorias del cliente, salvo {@code mode}. */
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(OutboundResilienceSupport.class, RestClientSupport.class, CoursesCatalogConfig.class,
                    StubClientsConfiguration.class)
            .withPropertyValues(
                    "app.clients.courses.base-url=http://gateway",
                    "app.clients.courses.cache-ttl=30s",
                    "app.clients.courses.max-cache-size=500");

    /**
     * Publica el {@link CoursesCatalogProperties} y el
     * {@link RestClient.Builder} que necesita el bean real.
     */
    @EnableConfigurationProperties(CoursesCatalogProperties.class)
    @Configuration
    static class RestClientSupport {

        /**
         * Constructor de {@link RestClient} para el bean http.
         * @return un builder sin configurar, alcanza para el test
         */
        @Bean
        RestClient.Builder restClientBuilder() {
            return RestClient.builder();
        }

        /**
         * Token técnico de prueba para el cliente M2M (HU-47).
         * @return proveedor que devuelve un token fijo
         */
        @Bean
        TechnicalTokenProvider technicalTokenProvider() {
            return target -> "test-token";
        }
    }

    @Test
    void modeHttpPublishesTheRealClient() {
        runner.withPropertyValues("app.clients.courses.mode=http")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(CohortOwnershipClient.class))
                            .isInstanceOf(HttpCohortOwnershipClient.class);
                    assertThat(context.getBean(CourseAiPolicyClient.class))
                            .isInstanceOf(HttpCourseAiPolicyClient.class);
                });
    }

    @Test
    void modeStubPublishesTheDouble() {
        runner.withPropertyValues("app.clients.courses.mode=stub")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(CohortOwnershipClient.class))
                            .isInstanceOf(PendingCohortOwnershipClient.class);
                    assertThat(context.getBean(CourseAiPolicyClient.class))
                            .isInstanceOf(PendingCourseAiPolicyClient.class);
                });
    }

    @Test
    void stubAiPolicyFailsClosed() {
        runner.withPropertyValues("app.clients.courses.mode=stub")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    CourseAiPolicyClient client = context.getBean(CourseAiPolicyClient.class);
                    assertThatThrownBy(() -> client.isAiEnabled(UUID.randomUUID()))
                            .isInstanceOf(CourseAiPolicyUnavailableException.class);
                });
    }

    @Test
    void invalidModeFailsToStart() {
        runner.withPropertyValues("app.clients.courses.mode=stubb")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void wiresTheConfiguredTimeoutIntoBothClients() {
        runner.withPropertyValues("app.clients.courses.mode=http", "app.clients.courses.timeout=3s")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertTimeoutOfConfiguredClient(
                            context.getBean(CohortOwnershipClient.class), 3000);
                    assertTimeoutOfConfiguredClient(
                            context.getBean(CourseAiPolicyClient.class), 3000);
                });
    }

    @Test
    void aNonPositiveTimeoutFailsToStart() {
        runner.withPropertyValues("app.clients.courses.mode=http", "app.clients.courses.timeout=0s")
                .run(context -> assertThat(context).hasFailed());
    }

    /**
     * Comprueba que el cliente tenga una fábrica HTTP con el timeout esperado.
     * @param client cliente HTTP real
     * @param expectedMillis timeout de lectura esperado
     */
    private static void assertTimeoutOfConfiguredClient(Object client, int expectedMillis) {
        RestClient restClient = (RestClient) ReflectionTestUtils.getField(client, "restClient");
        Object factory = ReflectionTestUtils.getField(restClient, "clientRequestFactory");

        assertThat(factory).isInstanceOf(JdkClientHttpRequestFactory.class);
        assertThat(ReflectionTestUtils.getField(factory, "readTimeout")).isEqualTo(Duration.ofMillis(expectedMillis));
    }
}
