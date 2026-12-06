package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.ClientMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class CoursesMaterialPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class)
            .withPropertyValues("app.clients.course-materials.base-url=http://gateway");

    @EnableConfigurationProperties(CoursesMaterialProperties.class)
    static class Config {
    }

    @Test
    @DisplayName("en modo http enlaza audience y scope del contrato M2M")
    void bindsHttpClientWithAudienceAndScope() {
        runner.withPropertyValues(
                        "app.clients.course-materials.mode=http",
                        "app.clients.course-materials.token-audience=course-service",
                        "app.clients.course-materials.token-scope=course.activities.read")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    CoursesMaterialProperties properties = context.getBean(CoursesMaterialProperties.class);
                    assertThat(properties.mode()).isEqualTo(ClientMode.HTTP);
                    assertThat(properties.tokenAudience()).isEqualTo("course-service");
                    assertThat(properties.tokenScope()).isEqualTo("course.activities.read");
                    assertThat(properties.tokenScopeContents()).isEqualTo("course.contents.read");
                });
    }

    @Test
    @DisplayName("en modo http enlaza el scope independiente de contenidos")
    void bindsTheContentsScope() {
        runner.withPropertyValues(
                        "app.clients.course-materials.mode=http",
                        "app.clients.course-materials.token-audience=course-service",
                        "app.clients.course-materials.token-scope=course.activities.read",
                        "app.clients.course-materials.token-scope-contents=course.contents.read")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(CoursesMaterialProperties.class).tokenScopeContents())
                            .isEqualTo("course.contents.read");
                });
    }

    @Test
    @DisplayName("en modo http no arranca sin el scope de contenidos")
    void httpModeRefusesToStartWithoutTheContentsScope() {
        runner.withPropertyValues(
                        "app.clients.course-materials.mode=http",
                        "app.clients.course-materials.token-audience=course-service",
                        "app.clients.course-materials.token-scope=course.activities.read",
                        "app.clients.course-materials.token-scope-contents=")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("en modo http no arranca sin audience")
    void httpModeRefusesToStartWithoutTheAudience() {
        runner.withPropertyValues(
                        "app.clients.course-materials.mode=http",
                        "app.clients.course-materials.token-scope=course.activities.read")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("en modo http no arranca sin scope")
    void httpModeRefusesToStartWithoutTheScope() {
        runner.withPropertyValues(
                        "app.clients.course-materials.mode=http",
                        "app.clients.course-materials.token-audience=course-service")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("en modo stub arranca sin el par de token")
    void stubModeStartsWithoutTheTokenPair() {
        runner.withPropertyValues("app.clients.course-materials.mode=stub")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(CoursesMaterialProperties.class).mode()).isEqualTo(ClientMode.STUB);
                });
    }
}
