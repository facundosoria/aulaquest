package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.ClientMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class CourseRestrictionsPropertiesTest {

    private static final String PREFIX = "app.clients.course-restrictions.";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class)
            .withPropertyValues(PREFIX + "base-url=http://gateway");

    @EnableConfigurationProperties(CourseRestrictionsProperties.class)
    static class Config {
    }

    @Test
    @DisplayName("en modo http enlaza audience, scope y los defaults del acta")
    void bindsHttpClientWithAudienceAndScope() {
        runner.withPropertyValues(
                        PREFIX + "mode=http",
                        PREFIX + "token-audience=course-service",
                        PREFIX + "token-scope=course.restrictions.read")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    CourseRestrictionsProperties properties = context.getBean(CourseRestrictionsProperties.class);
                    assertThat(properties.mode()).isEqualTo(ClientMode.HTTP);
                    assertThat(properties.tokenAudience()).isEqualTo("course-service");
                    assertThat(properties.tokenScope()).isEqualTo("course.restrictions.read");
                    assertThat(properties.path())
                            .isEqualTo("/api/course/course-sections/{courseSectionId}/restrictions");
                    assertThat(properties.activitiesPath())
                            .isEqualTo("/api/course/course-activities/{courseActivityId}/restrictions");
                    assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(2));
                });
    }

    @Test
    @DisplayName("en modo http no arranca sin audience")
    void httpModeRefusesToStartWithoutTheAudience() {
        runner.withPropertyValues(PREFIX + "mode=http", PREFIX + "token-scope=course.restrictions.read")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("en modo http no arranca sin scope")
    void httpModeRefusesToStartWithoutTheScope() {
        runner.withPropertyValues(PREFIX + "mode=http", PREFIX + "token-audience=course-service")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("en modo stub arranca sin el par de token")
    void stubModeStartsWithoutTheTokenPair() {
        runner.withPropertyValues(PREFIX + "mode=stub")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(CourseRestrictionsProperties.class).mode())
                            .isEqualTo(ClientMode.STUB);
                });
    }
}
