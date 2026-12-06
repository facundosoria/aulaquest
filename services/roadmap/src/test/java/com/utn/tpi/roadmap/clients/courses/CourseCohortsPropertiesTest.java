package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.ClientMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class CourseCohortsPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class)
            .withPropertyValues("app.clients.course-cohorts.base-url=http://gateway");

    @EnableConfigurationProperties(CourseCohortsProperties.class)
    static class Config {
    }

    @Test
    @DisplayName("en modo http enlaza audience, scope y defaults del listado")
    void bindsHttpClientWithAudienceAndScope() {
        runner.withPropertyValues(
                        "app.clients.course-cohorts.mode=http",
                        "app.clients.course-cohorts.token-audience=course-service",
                        "app.clients.course-cohorts.token-scope=course.enrollment.read")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    CourseCohortsProperties properties = context.getBean(CourseCohortsProperties.class);
                    assertThat(properties.mode()).isEqualTo(ClientMode.HTTP);
                    assertThat(properties.path()).isEqualTo("/api/course/course-cohorts");
                    assertThat(properties.status()).isEqualTo("ACTIVE");
                    assertThat(properties.pageSize()).isEqualTo(100);
                    assertThat(properties.tokenScope()).isEqualTo("course.enrollment.read");
                });
    }

    @Test
    @DisplayName("en modo http no arranca sin audience")
    void httpModeRefusesToStartWithoutTheAudience() {
        runner.withPropertyValues(
                        "app.clients.course-cohorts.mode=http",
                        "app.clients.course-cohorts.token-scope=course.enrollment.read")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("en modo http no arranca sin scope")
    void httpModeRefusesToStartWithoutTheScope() {
        runner.withPropertyValues(
                        "app.clients.course-cohorts.mode=http",
                        "app.clients.course-cohorts.token-audience=course-service")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("en modo stub arranca sin el par de token")
    void stubModeStartsWithoutTheTokenPair() {
        runner.withPropertyValues("app.clients.course-cohorts.mode=stub")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(CourseCohortsProperties.class).mode()).isEqualTo(ClientMode.STUB);
                });
    }
}
