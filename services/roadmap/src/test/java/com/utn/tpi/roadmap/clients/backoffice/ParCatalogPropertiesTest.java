package com.utn.tpi.roadmap.clients.backoffice;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class ParCatalogPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class)
            .withPropertyValues(
                    "app.clients.backoffice.base-url=http://gateway",
                    "app.clients.backoffice.parameters-path=/api/backoffice/parameters",
                    "app.clients.backoffice.cache-ttl=30s",
                    "app.clients.backoffice.max-cache-size=50");

    @EnableConfigurationProperties(ParCatalogProperties.class)
    static class Config {
    }

    @Test
    void bindsTheClientConfigurationWithTheDefaultTimeout() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            ParCatalogProperties properties = context.getBean(ParCatalogProperties.class);
            assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(2));
            assertThat(properties.failureTtl()).isEqualTo(Duration.ofSeconds(30));
            assertThat(properties.tokenAudience()).isEqualTo("backoffice-service");
            assertThat(properties.tokenScope()).isEqualTo("backoffice.parameters.read");
        });
    }

    @Test
    void bindsAnExplicitPositiveTimeout() {
        runner.withPropertyValues("app.clients.backoffice.timeout=4s").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(ParCatalogProperties.class).timeout())
                    .isEqualTo(Duration.ofSeconds(4));
        });
    }

    @Test
    void refusesNonPositiveTimeouts() {
        runner.withPropertyValues("app.clients.backoffice.timeout=0s")
                .run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("app.clients.backoffice.timeout=-1s")
                .run(context -> assertThat(context).hasFailed());
    }
}
