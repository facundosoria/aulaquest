package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.ClientMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class CourseSectionsPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class)
            .withPropertyValues("app.clients.course-sections.base-url=http://gateway");

    @EnableConfigurationProperties(CourseSectionsProperties.class)
    static class Config {
    }

    @Test
    @DisplayName("en modo http enlaza audience y scope del contrato M2M")
    void bindsHttpClientWithAudienceAndScope() {
        runner.withPropertyValues(
                        "app.clients.course-sections.mode=http",
                        "app.clients.course-sections.token-audience=course-service",
                        "app.clients.course-sections.token-scope=course.sections.read")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    CourseSectionsProperties properties = context.getBean(CourseSectionsProperties.class);
                    assertThat(properties.mode()).isEqualTo(ClientMode.HTTP);
                    assertThat(properties.tokenAudience()).isEqualTo("course-service");
                    assertThat(properties.tokenScope()).isEqualTo("course.sections.read");
                });
    }

    @Test
    @DisplayName("en modo http no arranca sin audience")
    void httpModeRefusesToStartWithoutTheAudience() {
        runner.withPropertyValues(
                        "app.clients.course-sections.mode=http",
                        "app.clients.course-sections.token-scope=course.sections.read")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("en modo http no arranca sin scope")
    void httpModeRefusesToStartWithoutTheScope() {
        runner.withPropertyValues(
                        "app.clients.course-sections.mode=http",
                        "app.clients.course-sections.token-audience=course-service")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("en modo stub arranca sin el par de token")
    void stubModeStartsWithoutTheTokenPair() {
        runner.withPropertyValues("app.clients.course-sections.mode=stub")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(CourseSectionsProperties.class).mode()).isEqualTo(ClientMode.STUB);
                });
    }

    @Test
    @DisplayName("un modo inválido no arranca")
    void refusesToStartWithAnInvalidMode() {
        runner.withPropertyValues("app.clients.course-sections.mode=stubb")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("max-pages toma el default 100")
    void defaultsMaxPagesToAHundred() {
        runner.withPropertyValues("app.clients.course-sections.mode=stub")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(CourseSectionsProperties.class).maxPages()).isEqualTo(100);
                });
    }

    @Test
    @DisplayName("un max-pages no positivo no arranca")
    void refusesANonPositiveMaxPages() {
        runner.withPropertyValues("app.clients.course-sections.mode=stub",
                        "app.clients.course-sections.max-pages=0")
                .run(context -> assertThat(context).hasFailed());
    }
}
