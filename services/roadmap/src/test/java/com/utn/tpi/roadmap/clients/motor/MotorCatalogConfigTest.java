package com.utn.tpi.roadmap.clients.motor;

import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.support.StubClientsConfiguration;
import com.utn.tpi.roadmap.support.OutboundResilienceSupport;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * T-01.8: {@code app.clients.motor.mode} elige el bean publicado. Los
 * consumidores dependen solo de {@link MotorCatalogClient}: no notan
 * la diferencia entre el cliente real y el doble pendiente.
 */
class MotorCatalogConfigTest {

    /** Runner con las properties obligatorias del cliente, salvo {@code mode}. */
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(OutboundResilienceSupport.class, RestClientSupport.class, MotorCatalogConfig.class,
                    StubClientsConfiguration.class)
            .withPropertyValues(
                    "app.clients.motor.base-url=http://gateway",
                    "app.clients.motor.exists-path=/api/engine-challenge/challenges/{challengeId}",
                    "app.clients.motor.timeout=2s",
                    "app.clients.motor.token-audience=",
                    "app.clients.motor.token-scope=");

    /**
     * Publica el {@link MotorCatalogProperties}, el
     * {@link RestClient.Builder} y el proveedor de tokens que necesita
     * el bean real.
     */
    @EnableConfigurationProperties({MotorCatalogProperties.class, MotorGradesProperties.class,
            MotorAttemptStakesProperties.class})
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
         * Proveedor de tokens que nunca se llama en este test.
         * @return un proveedor fijo
         */
        @Bean
        TechnicalTokenProvider technicalTokenProvider() {
            return target -> "test-token";
        }
    }

    @Test
    void modeHttpPublishesTheRealClient() {
        runner.withPropertyValues("app.clients.motor.mode=http")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(MotorCatalogClient.class))
                            .isInstanceOf(HttpMotorCatalogClient.class);
                    assertThat(context.getBean(MotorGradesClient.class))
                            .isInstanceOf(HttpMotorGradesClient.class);
                    assertThat(context.getBean(MotorGradesProperties.class).scope())
                            .isEqualTo("grades.roster.read");
                    // Propio, no el de 2s del catálogo: las notas se calculan con todos los intentos.
                    assertThat(context.getBean(MotorGradesProperties.class).timeout())
                            .isEqualTo(java.time.Duration.ofSeconds(5));
                    // #438: su propio scope y breaker, sobre la misma base del catálogo.
                    assertThat(context.getBean(MotorAttemptStakesClient.class))
                            .isInstanceOf(HttpMotorAttemptStakesClient.class);
                    assertThat(context.getBean(MotorAttemptStakesProperties.class).scope())
                            .isEqualTo("engine-challenge.attempt.stakes.read");
                });
    }

    @Test
    void modeStubPublishesThePendingDouble() {
        runner.withPropertyValues("app.clients.motor.mode=stub")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(MotorCatalogClient.class))
                            .isInstanceOf(PendingMotorCatalogClient.class);
                });
    }

    @Test
    void invalidModeFailsToStart() {
        runner.withPropertyValues("app.clients.motor.mode=stubb")
                .run(context -> assertThat(context).hasFailed());
    }
}
