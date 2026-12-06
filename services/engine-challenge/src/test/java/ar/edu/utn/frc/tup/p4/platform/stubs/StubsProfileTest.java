package ar.edu.utn.frc.tup.p4.platform.stubs;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import ar.edu.utn.frc.tup.p4.platform.config.DevStubServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.platform.config.DevCorsConfig;
import org.springframework.web.client.RestClient;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

/**
 * G09-HU04 CA3: stubs exist only when
 * {@code challenge.stubs.enabled=true}. This test checks bean conditions
 * without Testcontainers or a database.
 */
class StubsProfileTest {

    @Configuration
    @ComponentScan(basePackageClasses = RoadmapAuthorizationStubController.class)
    static class StubsPackageConfig {
    }

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(StubsPackageConfig.class, DevStubServiceTokenProvider.class, DevCorsConfig.class)
            .withBean(RestClient.class, RestClient::create)
            .withPropertyValues("app.cors.allowed-origins=http://localhost:3000")
            .withBean(ObjectMapper.class, ObjectMapper::new);

    @Test
    void stubsAreAbsentWhenThePropertyIsMissing() {
        contextRunner.run(context -> {
            assertThat(context).doesNotHaveBean(DevStubServiceTokenProvider.class);
            assertThat(context).doesNotHaveBean(RoadmapAuthorizationStubController.class);
            assertThat(context).doesNotHaveBean(CorrectionStubController.class);
            assertThat(context).doesNotHaveBean(EventosBusStubController.class);
            assertThat(context).doesNotHaveBean(CourseParametersStubController.class);
        });
    }

    @Test
    void stubsAreAbsentWhenThePropertyIsFalse() {
        contextRunner.withPropertyValues("challenge.stubs.enabled=false").run(context -> {
            assertThat(context).doesNotHaveBean(DevStubServiceTokenProvider.class);
            assertThat(context).doesNotHaveBean(RoadmapAuthorizationStubController.class);
            assertThat(context).doesNotHaveBean(CorrectionStubController.class);
            assertThat(context).doesNotHaveBean(EventosBusStubController.class);
            assertThat(context).doesNotHaveBean(CourseParametersStubController.class);
        });
    }

    @Test
    void stubsAreAbsentOutsideDevEvenWhenEnabled() {
        contextRunner.withPropertyValues("spring.profiles.active=prod", "challenge.stubs.enabled=true").run(context -> {
            assertThat(context).doesNotHaveBean(DevStubServiceTokenProvider.class);
            assertThat(context).doesNotHaveBean(RoadmapAuthorizationStubController.class);
            assertThat(context).doesNotHaveBean(CorrectionStubController.class);
            assertThat(context).doesNotHaveBean(EventosBusStubController.class);
            assertThat(context).doesNotHaveBean(CourseParametersStubController.class);
        });
    }

    @Test
    void stubsArePresentWhenThePropertyIsTrue() {
        contextRunner.withPropertyValues("spring.profiles.active=dev", "challenge.stubs.enabled=true").run(context -> {
            assertThat(context).hasSingleBean(DevStubServiceTokenProvider.class);
            assertThat(context).hasSingleBean(DevCorsConfig.class);
            assertThat(context).hasSingleBean(RoadmapAuthorizationStubController.class);
            assertThat(context).hasSingleBean(CorrectionStubController.class);
            assertThat(context).hasSingleBean(EventosBusStubController.class);
            assertThat(context).hasSingleBean(CourseParametersStubController.class);
        });
    }
}
