package com.utn.tpi.roadmap.clients.courses;

import com.utn.tpi.roadmap.clients.ClientMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class CourseGroupsPropertiesTest {

    private static final String PREFIX = "app.clients.course-groups.";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class)
            .withPropertyValues(PREFIX + "base-url=http://gateway");

    @EnableConfigurationProperties(CourseGroupsProperties.class)
    static class Config {
    }

    @Test
    @DisplayName("en modo http enlaza audience, los dos scopes y los defaults del acta")
    void bindsHttpClientWithAudienceAndScopes() {
        runner.withPropertyValues(
                        PREFIX + "mode=http",
                        PREFIX + "token-audience=course-service",
                        PREFIX + "groups-token-scope=course.groups.read",
                        PREFIX + "participants-token-scope=course.enrollment.read")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    CourseGroupsProperties properties = context.getBean(CourseGroupsProperties.class);
                    assertThat(properties.mode()).isEqualTo(ClientMode.HTTP);
                    assertThat(properties.tokenAudience()).isEqualTo("course-service");
                    assertThat(properties.groupsTokenScope()).isEqualTo("course.groups.read");
                    assertThat(properties.participantsTokenScope()).isEqualTo("course.enrollment.read");
                    assertThat(properties.groupsPath())
                            .isEqualTo("/api/course/course-cohorts/{courseCohortId}/groups");
                    assertThat(properties.participantsPath())
                            .isEqualTo("/api/course/course-cohorts/{courseCohortId}/participants");
                    assertThat(properties.pageSize()).isEqualTo(CourseGroupsProperties.MAX_PAGE_SIZE);
                    assertThat(properties.maxPages()).isEqualTo(100);
                    assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(2));
                });
    }

    @Test
    @DisplayName("en modo http no arranca sin audience")
    void httpModeRefusesToStartWithoutTheAudience() {
        runner.withPropertyValues(
                        PREFIX + "mode=http",
                        PREFIX + "groups-token-scope=course.groups.read",
                        PREFIX + "participants-token-scope=course.enrollment.read")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("en modo http no arranca sin el scope de comisiones")
    void httpModeRefusesToStartWithoutTheGroupsScope() {
        runner.withPropertyValues(
                        PREFIX + "mode=http",
                        PREFIX + "token-audience=course-service",
                        PREFIX + "participants-token-scope=course.enrollment.read")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("en modo http no arranca sin el scope de participantes")
    void httpModeRefusesToStartWithoutTheParticipantsScope() {
        runner.withPropertyValues(
                        PREFIX + "mode=http",
                        PREFIX + "token-audience=course-service",
                        PREFIX + "groups-token-scope=course.groups.read")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("no acepta una página más grande que el máximo de Courses")
    void refusesAPageLargerThanCoursesAccepts() {
        runner.withPropertyValues(PREFIX + "mode=stub", PREFIX + "page-size=101")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("en modo stub arranca sin audience ni scopes")
    void stubModeStartsWithoutTheTokenData() {
        runner.withPropertyValues(PREFIX + "mode=stub")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(CourseGroupsProperties.class).mode()).isEqualTo(ClientMode.STUB);
                });
    }
}
