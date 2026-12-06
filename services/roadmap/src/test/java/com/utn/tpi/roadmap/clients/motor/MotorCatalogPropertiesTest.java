package com.utn.tpi.roadmap.clients.motor;

import com.utn.tpi.roadmap.clients.ClientMode;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class MotorCatalogPropertiesTest {

    private static final String BASE_URL = "app.clients.motor.base-url";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class)
            .withPropertyValues(
                    BASE_URL + "=http://gateway",
                    "app.clients.motor.exists-path=/api/engine-challenge/challenges/{challengeId}",
                    "app.clients.motor.timeout=2s",
                    "app.clients.motor.token-audience=",
                    "app.clients.motor.token-scope=",
                    "app.clients.motor.mode=http");

    @EnableConfigurationProperties(MotorCatalogProperties.class)
    static class Config {
    }

    @Test
    void bindsTheClientConfiguration() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            MotorCatalogProperties properties = context.getBean(MotorCatalogProperties.class);
            assertThat(properties.baseUrl()).isEqualTo("http://gateway");
            assertThat(properties.existsPath()).isEqualTo("/api/engine-challenge/challenges/{challengeId}");
            assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(2));
            assertThat(properties.tokenAudience()).isEmpty();
            assertThat(properties.tokenScope()).isEmpty();
            assertThat(properties.mode()).isEqualTo(ClientMode.HTTP);
            assertThat(properties.poolPath()).isEqualTo("/api/engine-challenge/challenges");
            assertThat(properties.poolSize()).isEqualTo(100);
            assertThat(properties.poolMaxPages())
                    .isEqualTo(MotorCatalogProperties.DEFAULT_POOL_MAX_PAGES);
        });
    }

    @Test
    void refusesToStartWithoutTheGatewayUrl() {
        runner.withPropertyValues(BASE_URL + "=").run(context -> assertThat(context).hasFailed());
    }

    @Test
    void refusesToStartWithAnInvalidMode() {
        runner.withPropertyValues("app.clients.motor.mode=stubb")
                .run(context -> assertThat(context).hasFailed());
    }
}
