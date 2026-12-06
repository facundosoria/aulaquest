package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.ClientMode;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class CoursesCatalogPropertiesTest {

    private static final String BASE_URL = "app.clients.courses.base-url";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class)
            .withPropertyValues(
                    BASE_URL + "=http://gateway",
                    "app.clients.courses.cache-ttl=30s",
                    "app.clients.courses.max-cache-size=500",
                    "app.clients.courses.mode=http");

    @EnableConfigurationProperties(CoursesCatalogProperties.class)
    static class Config {
    }

    @Test
    void bindsTheClientConfiguration() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            CoursesCatalogProperties properties = context.getBean(CoursesCatalogProperties.class);
            assertThat(properties.baseUrl()).isEqualTo("http://gateway");
            assertThat(properties.cacheTtl()).isEqualTo(Duration.ofSeconds(30));
            assertThat(properties.failureTtl()).isEqualTo(Duration.ofSeconds(30));
            assertThat(properties.aiPolicyFailureTtl()).isEqualTo(Duration.ofSeconds(30));
            assertThat(properties.maxCacheSize()).isEqualTo(500);
            assertThat(properties.mode()).isEqualTo(ClientMode.HTTP);
            assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(2));
            assertThat(properties.visibilityFallbackPath())
                    .isEqualTo(CoursesCatalogProperties.DEFAULT_VISIBILITY_FALLBACK_PATH);
            assertThat(properties.visibilityFallbackTokenScope())
                    .isEqualTo(CoursesCatalogProperties.DEFAULT_VISIBILITY_FALLBACK_TOKEN_SCOPE);
        });
    }

    @Test
    void bindsAnExplicitPositiveTimeout() {
        runner.withPropertyValues("app.clients.courses.timeout=4s").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(CoursesCatalogProperties.class).timeout())
                    .isEqualTo(Duration.ofSeconds(4));
        });
    }

    @Test
    void refusesNonPositiveTimeouts() {
        runner.withPropertyValues("app.clients.courses.timeout=0s")
                .run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("app.clients.courses.timeout=-2s")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void refusesToStartWithoutTheGatewayUrl() {
        runner.withPropertyValues(BASE_URL + "=").run(context -> assertThat(context).hasFailed());
    }

    @Test
    void refusesToStartWithAnInvalidMode() {
        runner.withPropertyValues("app.clients.courses.mode=stubb")
                .run(context -> assertThat(context).hasFailed());
    }
}
