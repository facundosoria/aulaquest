package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** Startup validation of the course teaching-membership boundary (issue #76). */
class TeachingMembershipPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesOnly.class);

    @Configuration
    @EnableConfigurationProperties(TeachingMembershipProperties.class)
    static class PropertiesOnly {
    }

    @Test
    void bindsTheAgreedCourseContract() {
        runner.withPropertyValues(
                "app.assessment.course.memberships-path=/api/course/course-cohorts/{courseCohortId}/teaching-memberships/{userId}",
                "app.assessment.course.audience=course-service",
                "app.assessment.course.scope=course.teaching-membership.read",
                "app.assessment.course.connect-timeout=PT2S",
                "app.assessment.course.read-timeout=PT3S").run(context -> {
            TeachingMembershipProperties properties = context.getBean(TeachingMembershipProperties.class);
            assertThat(properties.audience()).isEqualTo("course-service");
            assertThat(properties.scope()).isEqualTo("course.teaching-membership.read");
            assertThat(properties.connectTimeout()).isEqualTo(Duration.ofSeconds(2));
            assertThat(properties.readTimeout()).isEqualTo(Duration.ofSeconds(3));
        });
    }

    @Test
    void rejectsAPathWithoutPlaceholdersAndNonPositiveTimeouts() {
        runner.withPropertyValues(
                "app.assessment.course.memberships-path=/api/course/members",
                "app.assessment.course.audience=course-service",
                "app.assessment.course.scope=course.teaching-membership.read",
                "app.assessment.course.connect-timeout=PT2S",
                "app.assessment.course.read-timeout=PT3S").run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues(
                "app.assessment.course.memberships-path=/x/{courseCohortId}/{userId}",
                "app.assessment.course.audience=course-service",
                "app.assessment.course.scope=course.teaching-membership.read",
                "app.assessment.course.connect-timeout=PT0S",
                "app.assessment.course.read-timeout=PT3S").run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues(
                "app.assessment.course.memberships-path=/x/{courseCohortId}/{userId}",
                "app.assessment.course.audience=",
                "app.assessment.course.scope=course.teaching-membership.read",
                "app.assessment.course.connect-timeout=PT2S",
                "app.assessment.course.read-timeout=PT3S").run(context -> assertThat(context).hasFailed());
    }
}
